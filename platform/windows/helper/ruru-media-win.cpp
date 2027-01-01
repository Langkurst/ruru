// ruru-media-win: what is playing on this PC, for Ruru's Now Playing card (C++/WinRT). Windows keeps
// one list of media sessions (Spotify, browsers, VLC, Apple Music, ...) for its volume flyout; this
// program reads it and tells Ruru when it changes. The JVM cannot call WinRT, so a small program
// does, and talks over stdin/stdout as the Bluetooth LE helper (ruru-ble-win) does. Built by
// platform/windows/helper/build-media.ps1 (CI bundles it with the app).
//
// Commands (command line, or one per line on stdin):
//   version      -> "ruru-media-win <n>"
//   selftest     -> checks this program's own parsing, prints "selftest OK"
//   once         -> one state line, then exits
//   (none)       -> watches: a state line now and one each time something changes, until "close"
//                   or the end of stdin. Never polls: Windows tells it when a session changes.
//   on stdin while watching:  play | pause | next | previous | seek <milliseconds> | close
//
// One JSON object per line on stdout, always with "v":1 and "state":
//   {"v":1,"state":"none"}                                   nothing is playing or paused
//   {"v":1,"state":"playing"|"paused"|"stopped","app":"Spotify.exe","title":"..","artist":"..",
//    "album":"..","genre":"..","art":"C:\\...\\ruru-media-art-1-2.img" | null,"rate":1.0,
//    "canPlayPause":true,"canNext":true,"canPrev":true,"canSeek":true,"pos":12345,"dur":210000}
//   {"v":1,"state":"error","message":".."}
// "pos" and "dur" are milliseconds (null when the app does not say); "pos" is the position at the moment
// the line is written. "art" is a temporary file holding the cover as the app gave it; Ruru reads it
// at once and the helper deletes older ones (and its own at exit).
//
// Safety (CLAUDE.md): this reads what Windows already shows in its media flyout, and sends play,
// pause, next, previous or a new position to the app that is playing. No Bluetooth, no files but the cover pictures
// in the temp folder, no network.

#include <windows.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstdint>
#include <cstdio>
#include <deque>
#include <mutex>
#include <optional>
#include <string>
#include <thread>
#include <vector>

#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Foundation.Collections.h>
#include <winrt/Windows.Media.Control.h>
#include <winrt/Windows.Storage.Streams.h>

#pragma comment(lib, "windowsapp")

using namespace winrt;
using namespace Windows::Foundation;
using namespace Windows::Media::Control;
using namespace Windows::Storage::Streams;

namespace {

constexpr int kProtocolVersion = 1;
constexpr uint32_t kMaxArtBytes = 6u * 1024u * 1024u;

// ---- Output ---------------------------------------------------------------------------------

std::mutex g_out;

void writeAll(HANDLE h, const void* data, size_t size) {
    auto p = static_cast<const uint8_t*>(data);
    while (size > 0) {
        DWORD n = 0;
        if (!WriteFile(h, p, static_cast<DWORD>(size), &n, nullptr) || n == 0) ExitProcess(5); // Ruru went away
        p += n;
        size -= n;
    }
}

void outLine(const std::string& line) {
    std::lock_guard<std::mutex> lock(g_out);
    std::string s = line + "\n";
    writeAll(GetStdHandle(STD_OUTPUT_HANDLE), s.data(), s.size());
}

void logLine(const std::string& line) {
    std::string s = line + "\n";
    DWORD n = 0;
    WriteFile(GetStdHandle(STD_ERROR_HANDLE), s.data(), static_cast<DWORD>(s.size()), &n, nullptr);
}

std::string jsonEscape(const std::string& s) {
    std::string o;
    o.reserve(s.size() + 2);
    for (unsigned char c : s) {
        switch (c) {
            case '"': o += "\\\""; break;
            case '\\': o += "\\\\"; break;
            case '\n': o += "\\n"; break;
            case '\r': o += "\\r"; break;
            case '\t': o += "\\t"; break;
            default:
                if (c < 0x20) {
                    char b[8];
                    snprintf(b, sizeof b, "\\u%04x", c);
                    o += b;
                } else {
                    o += static_cast<char>(c);
                }
        }
    }
    return o;
}

std::string quoted(const std::string& s) { return "\"" + jsonEscape(s) + "\""; }

// ---- Input ----------------------------------------------------------------------------------

std::optional<std::string> readLine() {
    static std::string pending;
    HANDLE in = GetStdHandle(STD_INPUT_HANDLE);
    for (;;) {
        auto nl = pending.find('\n');
        if (nl != std::string::npos) {
            std::string line = pending.substr(0, nl);
            pending.erase(0, nl + 1);
            if (!line.empty() && line.back() == '\r') line.pop_back();
            return line;
        }
        char buf[512];
        DWORD n = 0;
        if (!ReadFile(in, buf, sizeof buf, &n, nullptr) || n == 0) return std::nullopt; // end of input
        pending.append(buf, n);
        if (pending.size() > 4096) pending.clear(); // no command is that long
    }
}

enum class Cmd { None, Play, Pause, Next, Previous, Seek, Close };

// "seek 83500" asks for 83.5 seconds into the track; the number goes to [arg] (whole milliseconds, 0 to 100 hours).
Cmd parseCommand(const std::string& line, int64_t* arg = nullptr) {
    std::string t;
    for (char c : line) {
        if (c != ' ' && c != '\t' && c != '\r') t += static_cast<char>(tolower(static_cast<unsigned char>(c)));
    }
    if (t == "play") return Cmd::Play;
    if (t == "pause") return Cmd::Pause;
    if (t == "next") return Cmd::Next;
    if (t == "previous" || t == "prev") return Cmd::Previous;
    if (t == "close") return Cmd::Close;
    if (t.rfind("seek", 0) == 0 && t.size() > 4 && t.size() <= 4 + 12) {
        int64_t ms = 0;
        for (size_t i = 4; i < t.size(); i++) {
            if (t[i] < '0' || t[i] > '9') return Cmd::None;
            ms = ms * 10 + (t[i] - '0');
        }
        if (ms > 360000000LL) return Cmd::None; // 100 hours: no track is longer
        if (arg) *arg = ms;
        return Cmd::Seek;
    }
    return Cmd::None;
}

// ---- State ----------------------------------------------------------------------------------

struct State {
    bool present = false;
    std::string app, title, artist, album, genre, art;
    int64_t posMs = -1, durMs = -1;
    double rate = 1.0;
    std::string status = "stopped";
    bool canPlayPause = false, canNext = false, canPrev = false, canSeek = false;
};

std::mutex g_m;
std::condition_variable g_cv;
bool g_dirty = true;
bool g_artHint = false; // a media-properties event happened: the cover may have arrived
std::atomic<bool> g_quit{false};
GlobalSystemMediaTransportControlsSession g_chosen{nullptr};

void poke(bool artMayHaveChanged) {
    {
        std::lock_guard<std::mutex> lock(g_m);
        g_dirty = true;
        if (artMayHaveChanged) g_artHint = true;
    }
    g_cv.notify_all();
}

template <typename Op>
bool finished(Op const& op, int ms) {
    return op.wait_for(std::chrono::milliseconds(ms)) == AsyncStatus::Completed;
}

// The cover of the current track: fetched when the track changes, or again (a few times) when the app
// sends its cover after its title. Written to a temp file; the newest few are kept.
std::string g_artKey, g_artPath;
int g_artTries = 0;
int g_artSeq = 0;
std::deque<std::wstring> g_artFiles;

void forgetArtFiles(size_t keep) {
    while (g_artFiles.size() > keep) {
        DeleteFileW(g_artFiles.front().c_str());
        g_artFiles.pop_front();
    }
}

std::string fetchArt(GlobalSystemMediaTransportControlsSessionMediaProperties const& props) {
    try {
        auto ref = props.Thumbnail();
        if (!ref) return {};
        auto open = ref.OpenReadAsync();
        if (!finished(open, 3000)) {
            open.Cancel();
            return {};
        }
        auto stream = open.GetResults();
        uint64_t size = stream.Size();
        if (size == 0 || size > kMaxArtBytes) return {};
        DataReader reader(stream);
        auto load = reader.LoadAsync(static_cast<uint32_t>(size));
        if (!finished(load, 3000)) {
            load.Cancel();
            return {};
        }
        std::vector<uint8_t> bytes(static_cast<size_t>(size));
        reader.ReadBytes(bytes);
        wchar_t dir[MAX_PATH + 1];
        DWORD n = GetTempPathW(MAX_PATH, dir);
        if (n == 0 || n > MAX_PATH) return {};
        std::wstring path = std::wstring(dir, n) + L"ruru-media-art-" + std::to_wstring(GetCurrentProcessId()) + L"-" + std::to_wstring(++g_artSeq) + L".img";
        HANDLE f = CreateFileW(path.c_str(), GENERIC_WRITE, 0, nullptr, CREATE_ALWAYS, FILE_ATTRIBUTE_TEMPORARY, nullptr);
        if (f == INVALID_HANDLE_VALUE) return {};
        DWORD wrote = 0;
        bool ok = WriteFile(f, bytes.data(), static_cast<DWORD>(bytes.size()), &wrote, nullptr) && wrote == bytes.size();
        CloseHandle(f);
        if (!ok) {
            DeleteFileW(path.c_str());
            return {};
        }
        g_artFiles.push_back(path);
        forgetArtFiles(3);
        return to_string(hstring(path));
    } catch (hresult_error const& e) {
        logLine("cover: " + to_string(e.message()));
        return {};
    }
}

int64_t spanToMs(TimeSpan t) { return std::chrono::duration_cast<std::chrono::milliseconds>(t).count(); }

State readState(GlobalSystemMediaTransportControlsSessionManager const& mgr, bool artHint) {
    State st;
    GlobalSystemMediaTransportControlsSession pick{nullptr};
    for (auto const& s : mgr.GetSessions()) {
        if (s.GetPlaybackInfo().PlaybackStatus() == GlobalSystemMediaTransportControlsSessionPlaybackStatus::Playing) {
            pick = s;
            break;
        }
    }
    if (!pick) pick = mgr.GetCurrentSession();
    {
        std::lock_guard<std::mutex> lock(g_m);
        g_chosen = pick;
    }
    if (!pick) return st;

    auto pb = pick.GetPlaybackInfo();
    using Status = GlobalSystemMediaTransportControlsSessionPlaybackStatus;
    switch (pb.PlaybackStatus()) {
        case Status::Playing: st.status = "playing"; break;
        case Status::Paused: st.status = "paused"; break;
        default: st.status = "stopped"; break;
    }
    auto controls = pb.Controls();
    st.canPlayPause = controls.IsPlayEnabled() || controls.IsPauseEnabled() || controls.IsPlayPauseToggleEnabled();
    st.canNext = controls.IsNextEnabled();
    st.canPrev = controls.IsPreviousEnabled();
    st.canSeek = controls.IsPlaybackPositionEnabled();
    if (auto r = pb.PlaybackRate()) st.rate = r.Value();
    st.app = to_string(pick.SourceAppUserModelId());

    auto asked = pick.TryGetMediaPropertiesAsync();
    if (!finished(asked, 3000)) {
        asked.Cancel();
        return st; // present stays false: nothing to show for an app that does not answer
    }
    auto props = asked.GetResults();
    st.title = to_string(props.Title());
    st.artist = to_string(props.Artist());
    st.album = to_string(props.AlbumTitle());
    if (auto genres = props.Genres()) {
        for (auto const& g : genres) {
            if (st.genre.size() > 100) break;
            if (!st.genre.empty()) st.genre += ", ";
            st.genre += to_string(g);
        }
    }
    if (st.title.empty() && st.artist.empty()) return st; // a session with no track (an idle player)
    st.present = true;

    auto timeline = pick.GetTimelineProperties();
    int64_t start = spanToMs(timeline.StartTime());
    int64_t end = spanToMs(timeline.EndTime());
    if (end > start) {
        st.durMs = end - start;
        int64_t pos = spanToMs(timeline.Position()) - start;
        // Apps report the position as of LastUpdatedTime; bring it to now when they say it is playing.
        if (st.status == "playing") {
            auto age = std::chrono::duration_cast<std::chrono::milliseconds>(clock::now() - timeline.LastUpdatedTime()).count();
            if (age > 0 && age < 6LL * 3600 * 1000) pos += static_cast<int64_t>(static_cast<double>(age) * st.rate);
        }
        st.posMs = std::clamp<int64_t>(pos, 0, st.durMs);
    }

    std::string key = st.app + "|" + st.title + "|" + st.artist + "|" + st.album;
    if (key != g_artKey) {
        g_artKey = key;
        g_artPath.clear();
        g_artTries = 0;
        artHint = true;
    }
    if (g_artPath.empty() && artHint && g_artTries < 4) {
        g_artTries++;
        g_artPath = fetchArt(props);
    }
    st.art = g_artPath;
    return st;
}

std::string g_lastBody;
int64_t g_lastPos = -1;
std::chrono::steady_clock::time_point g_lastAt;

// Every field but the position, without the closing brace.
std::string bodyJson(const State& st) {
    std::string head = "{\"v\":" + std::to_string(kProtocolVersion);
    if (!st.present) return head + ",\"state\":\"none\"";
    std::string o = head + ",\"state\":" + quoted(st.status);
    o += ",\"app\":" + quoted(st.app) + ",\"title\":" + quoted(st.title) + ",\"artist\":" + quoted(st.artist) + ",\"album\":" + quoted(st.album) + ",\"genre\":" + quoted(st.genre);
    o += ",\"art\":" + (st.art.empty() ? std::string("null") : quoted(st.art));
    char buf[64];
    snprintf(buf, sizeof buf, ",\"rate\":%.3f", st.rate);
    o += buf;
    o += std::string(",\"canPlayPause\":") + (st.canPlayPause ? "true" : "false");
    o += std::string(",\"canNext\":") + (st.canNext ? "true" : "false");
    o += std::string(",\"canPrev\":") + (st.canPrev ? "true" : "false");
    o += std::string(",\"canSeek\":") + (st.canSeek ? "true" : "false");
    return o;
}

// Writes the state unless it is what Ruru already has: same fields, and a position within a second and
// a half of where Ruru's own clock has got to.
void emit(const State& st, bool force) {
    std::string body = bodyJson(st);
    auto now = std::chrono::steady_clock::now();
    if (!force && body == g_lastBody) {
        if (!st.present) return;
        if (st.posMs < 0 && g_lastPos < 0) return;
        double elapsed = std::chrono::duration<double, std::milli>(now - g_lastAt).count();
        double predicted = static_cast<double>(g_lastPos) + (st.status == "playing" ? elapsed * st.rate : 0.0);
        if (st.posMs >= 0 && g_lastPos >= 0 && std::abs(static_cast<double>(st.posMs) - predicted) < 1500.0) return;
    }
    g_lastBody = body;
    g_lastPos = st.posMs;
    g_lastAt = now;
    if (!st.present) {
        outLine(body + "}");
        return;
    }
    std::string pos = st.posMs >= 0 ? std::to_string(st.posMs) : "null";
    std::string dur = st.durMs >= 0 ? std::to_string(st.durMs) : "null";
    outLine(body + ",\"pos\":" + pos + ",\"dur\":" + dur + "}");
}

// ---- Sessions to listen to --------------------------------------------------------------------

struct Sub {
    GlobalSystemMediaTransportControlsSession session{nullptr};
    event_token props, playback, timeline;
};
std::vector<Sub> g_subs;

void syncSubs(GlobalSystemMediaTransportControlsSessionManager const& mgr) {
    std::vector<GlobalSystemMediaTransportControlsSession> now;
    for (auto const& s : mgr.GetSessions()) now.push_back(s);
    for (auto it = g_subs.begin(); it != g_subs.end();) {
        if (std::find(now.begin(), now.end(), it->session) == now.end()) {
            try {
                it->session.MediaPropertiesChanged(it->props);
                it->session.PlaybackInfoChanged(it->playback);
                it->session.TimelinePropertiesChanged(it->timeline);
            } catch (hresult_error const&) {}
            it = g_subs.erase(it);
        } else {
            ++it;
        }
    }
    for (auto const& s : now) {
        bool known = std::any_of(g_subs.begin(), g_subs.end(), [&](const Sub& x) { return x.session == s; });
        if (known) continue;
        Sub sub;
        sub.session = s;
        sub.props = s.MediaPropertiesChanged([](auto&&, auto&&) { poke(true); });
        sub.playback = s.PlaybackInfoChanged([](auto&&, auto&&) { poke(false); });
        sub.timeline = s.TimelinePropertiesChanged([](auto&&, auto&&) { poke(false); });
        g_subs.push_back(std::move(sub));
    }
}

void doCommand(Cmd cmd, int64_t arg) {
    GlobalSystemMediaTransportControlsSession s{nullptr};
    {
        std::lock_guard<std::mutex> lock(g_m);
        s = g_chosen;
    }
    if (!s) return;
    try {
        switch (cmd) {
            case Cmd::Play: s.TryPlayAsync().get(); break;
            case Cmd::Pause: s.TryPauseAsync().get(); break;
            case Cmd::Next: s.TrySkipNextAsync().get(); break;
            case Cmd::Previous: s.TrySkipPreviousAsync().get(); break;
            case Cmd::Seek: {
                // The session's position is measured from its StartTime, which is usually zero but need not be.
                // Ticks are 100 ns; the app is asked only when it says it takes a position (the same flag as "canSeek").
                auto controls = s.GetPlaybackInfo().Controls();
                if (!controls.IsPlaybackPositionEnabled()) break;
                auto timeline = s.GetTimelineProperties();
                int64_t start = spanToMs(timeline.StartTime());
                int64_t end = spanToMs(timeline.EndTime());
                int64_t target = std::clamp<int64_t>(arg, 0, end > start ? end - start : arg) + start;
                s.TryChangePlaybackPositionAsync(target * 10000).get();
                break;
            }
            default: break;
        }
    } catch (hresult_error const& e) {
        logLine("command: " + to_string(e.message()));
    }
    poke(false);
}

int cmdWatch(bool once) {
    auto mgr = GlobalSystemMediaTransportControlsSessionManager::RequestAsync().get();
    if (once) {
        emit(readState(mgr, true), true);
        forgetArtFiles(1);
        return 0;
    }
    mgr.SessionsChanged([](auto&&, auto&&) { poke(false); });
    mgr.CurrentSessionChanged([](auto&&, auto&&) { poke(true); });
    std::thread([] {
        while (auto line = readLine()) {
            int64_t arg = 0;
            Cmd c = parseCommand(*line, &arg);
            if (c == Cmd::Close) break;
            if (c != Cmd::None) doCommand(c, arg);
        }
        g_quit = true;
        g_cv.notify_all();
    }).detach();

    for (;;) {
        {
            std::unique_lock<std::mutex> lock(g_m);
            g_cv.wait(lock, [] { return g_dirty || g_quit.load(); });
            if (g_quit) break;
        }
        std::this_thread::sleep_for(std::chrono::milliseconds(150)); // several events for one change become one line
        bool hint;
        {
            std::lock_guard<std::mutex> lock(g_m);
            g_dirty = false;
            hint = g_artHint;
            g_artHint = false;
        }
        try {
            syncSubs(mgr);
            emit(readState(mgr, hint), false);
        } catch (hresult_error const& e) {
            logLine("read: " + to_string(e.message()));
        }
    }
    forgetArtFiles(0);
    return 0;
}

int selftest() {
    int failures = 0;
    auto expect = [&](bool ok, const char* what) {
        if (!ok) {
            logLine(std::string("selftest FAIL: ") + what);
            failures++;
        }
    };
    expect(jsonEscape("a\"b\\c\nd") == "a\\\"b\\\\c\\nd", "json escapes quote, backslash, newline");
    expect(jsonEscape(std::string("x\x01y")) == "x\\u0001y", "json escapes control characters");
    expect(jsonEscape("caf\xC3\xA9") == "caf\xC3\xA9", "UTF-8 passes through");
    expect(parseCommand("play") == Cmd::Play && parseCommand(" Pause \r") == Cmd::Pause, "play and pause");
    expect(parseCommand("next") == Cmd::Next && parseCommand("previous") == Cmd::Previous && parseCommand("prev") == Cmd::Previous, "skips");
    int64_t seekMs = -1;
    expect(parseCommand("seek 83500", &seekMs) == Cmd::Seek && seekMs == 83500, "seek takes whole milliseconds");
    expect(parseCommand(" SEEK\t0 \r", &seekMs) == Cmd::Seek && seekMs == 0, "seek to the start");
    expect(parseCommand("seek") == Cmd::None && parseCommand("seek -5") == Cmd::None && parseCommand("seek 12x") == Cmd::None, "seek needs a plain number");
    expect(parseCommand("seek 999999999999") == Cmd::None && parseCommand("seek 360000001") == Cmd::None, "seek has a limit");
    expect(parseCommand("close") == Cmd::Close && parseCommand("format c:") == Cmd::None && parseCommand("") == Cmd::None, "close and unknown");
    State none;
    expect(bodyJson(none) == "{\"v\":1,\"state\":\"none\"", "empty state");
    State st;
    st.present = true;
    st.status = "playing";
    st.app = "Spotify.exe";
    st.title = "T \"q\"";
    expect(bodyJson(st).find("\"title\":\"T \\\"q\\\"\"") != std::string::npos, "title is escaped");
    expect(bodyJson(st).find("\"art\":null") != std::string::npos, "no cover is null");
    expect(bodyJson(st).find("\"canSeek\":false") != std::string::npos, "seek is off until the app says so");
    st.canSeek = true;
    expect(bodyJson(st).find("\"canSeek\":true") != std::string::npos, "seek can be on");
    if (failures == 0) outLine("selftest OK");
    return failures == 0 ? 0 : 1;
}

int run(const std::vector<std::string>& args) {
    const std::string cmd = args.empty() ? "watch" : args[0];
    if (cmd == "version") {
        outLine("ruru-media-win " + std::to_string(kProtocolVersion));
        return 0;
    }
    if (cmd == "selftest") return selftest();
    if (cmd == "once") return cmdWatch(true);
    if (cmd == "watch") return cmdWatch(false);
    outLine("{\"v\":1,\"state\":\"error\",\"message\":\"unknown command\"}");
    return 0;
}

} // namespace

int main(int argc, char** argv) {
    init_apartment(apartment_type::multi_threaded);
    std::vector<std::string> args;
    for (int i = 1; i < argc; i++) args.push_back(argv[i]);
    try {
        return run(args);
    } catch (hresult_error const& e) {
        outLine("{\"v\":1,\"state\":\"error\",\"message\":" + quoted(to_string(e.message())) + "}");
        return 3;
    } catch (std::exception const& e) {
        outLine("{\"v\":1,\"state\":\"error\",\"message\":" + quoted(e.what()) + "}");
        return 3;
    }
}
