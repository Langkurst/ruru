package io.github.langkurst.ruru.app.eq

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One of the person's own library profiles, as the manage sheet needs it (plain values, so it does not depend on the list's row type). */
data class OwnProfile(val id: String, val title: String, val note: String?, val name: String?, val tags: List<String>)

/** What the sheet says after a request: it worked, or why not. */
sealed interface ManageMessage {
    data object Saved : ManageMessage
    data object Updated : ManageMessage
    data class Failed(val failure: OwnerFailure) : ManageMessage
}

/** What the manage sheet draws. [profile] is null while the sheet is closed. */
data class ManageUi(
    val profile: OwnProfile? = null,
    val title: String = "",
    val note: String = "",
    val name: String = "",
    val tags: List<String> = emptyList(),
    val busy: Boolean = false,
    val message: ManageMessage? = null,
    /** True while the delete question is showing. */
    val askDelete: Boolean = false,
    /** The nickname last used, offered when the name field is empty (the person presses the suggestion to use it; it is never sent on its own). */
    val suggestedName: String = "",
) {
    val open: Boolean get() = profile != null
    val canSave: Boolean get() = profile != null && !busy && title.trim().isNotEmpty()
}

/**
 * Editing, updating and deleting one of the person's own uploads. Every request is sent only after a button press, through
 * [api]; [onChanged] is called when the library has accepted a change (so the list can be asked again). The nickname used is
 * remembered in [identity]. [currentCode] gives the code of the sound in the Pro EQ now, the way the Share button gets it.
 */
class LibraryManageModel(
    private val api: LibraryOwnerApi,
    private val identity: OwnerIdentity,
    private val currentCode: () -> String,
    private val scope: CoroutineScope,
    private val onChanged: () -> Unit = {},
) {
    private val current = MutableStateFlow(ManageUi())
    val ui: StateFlow<ManageUi> = current

    /** Goes up each time the sheet is opened or closed, so the answer to a request made for an earlier sheet never shows on a later one. */
    private var epoch = 0

    fun open(p: OwnProfile) {
        epoch++
        current.value = ManageUi(
            profile = p,
            title = p.title.take(MAX_TITLE),
            note = p.note.orEmpty().take(MAX_NOTE),
            name = p.name.orEmpty().take(OwnerKeys.MAX_NAME),
            suggestedName = identity.nickname,
            tags = p.tags.filter { it in LibraryTags.all }.distinct().take(OwnerKeys.MAX_TAGS),
        )
    }

    fun close() {
        epoch++
        current.value = ManageUi()
    }

    /** The person pressed the suggested nickname: it goes into the name field. */
    fun useSuggestedName() = current.update { if (it.suggestedName.isEmpty()) it else it.copy(name = it.suggestedName, message = null) }

    fun setTitle(text: String) = current.update { it.copy(title = text.take(MAX_TITLE), message = null) }
    fun setNote(text: String) = current.update { it.copy(note = text.take(MAX_NOTE), message = null) }
    fun setName(text: String) = current.update { it.copy(name = text.take(OwnerKeys.MAX_NAME), message = null) }

    /** Turns a tag on or off; at most [OwnerKeys.MAX_TAGS] can be on, so a fourth is ignored until one is turned off. */
    fun toggleTag(slug: String) = current.update { ui ->
        if (slug !in LibraryTags.all) return@update ui
        val next = when {
            slug in ui.tags -> ui.tags - slug
            ui.tags.size >= OwnerKeys.MAX_TAGS -> ui.tags
            else -> ui.tags + slug
        }
        ui.copy(tags = next, message = null)
    }

    /** Send the edited title, note, name and tags. */
    fun save() {
        val ui = current.value
        val p = ui.profile ?: return
        if (!ui.canSave) return
        // The name is sent only when the person changed that field, so a title-only edit never gives a profile a name it did not have.
        val name = ui.name.trim().takeIf { it != p.name.orEmpty().trim() }
        run(ManageMessage.Saved) {
            api.edit(p.id, OwnerEdit(title = ui.title.trim(), note = ui.note.trim(), name = name, tags = ui.tags))
            if (!name.isNullOrEmpty()) identity.nickname = name
        }
    }

    /** Send the sound in the Pro EQ now as a new version of this profile. Votes, title, name and tags stay. */
    fun updateToCurrent() {
        val ui = current.value
        val p = ui.profile ?: return
        if (ui.busy) return
        run(ManageMessage.Updated) { api.newVersion(p.id, currentCode()) }
    }

    fun askDelete() = current.update { if (it.profile != null && !it.busy) it.copy(askDelete = true, message = null) else it }

    fun cancelDelete() = current.update { it.copy(askDelete = false) }

    /** The person confirmed: the profile, all its versions and votes are removed, and the sheet closes. */
    fun confirmDelete() {
        val ui = current.value
        val p = ui.profile ?: return
        if (!ui.askDelete || ui.busy) return
        current.update { it.copy(busy = true, askDelete = false, message = null) }
        val mine = epoch
        scope.launch {
            try {
                api.delete(p.id)
                if (mine == epoch) current.value = ManageUi()
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(mine, e)
            }
        }
    }

    private fun run(done: ManageMessage, request: suspend () -> Unit) {
        if (current.value.busy) return
        current.update { it.copy(busy = true, message = null, askDelete = false) }
        val mine = epoch
        scope.launch {
            try {
                request()
                if (mine == epoch) current.update { it.copy(busy = false, message = done) }
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(mine, e)
            }
        }
    }

    /** A request failed. The sheet shows why only if it is still the sheet the request was made for; when the answer was lost or the library failed, the change may have gone through, so the list is asked again. */
    private fun failed(mine: Int, e: Exception) {
        val why = failureOf(e)
        if (mine == epoch) current.update { it.copy(busy = false, message = ManageMessage.Failed(why)) }
        if (why == OwnerFailure.OTHER || why == OwnerFailure.OFFLINE) onChanged()
    }

    private fun failureOf(e: Exception): OwnerFailure = (e as? OwnerException)?.failure ?: OwnerFailure.OTHER

    companion object {
        const val MAX_TITLE = 80
        const val MAX_NOTE = 280
    }
}
