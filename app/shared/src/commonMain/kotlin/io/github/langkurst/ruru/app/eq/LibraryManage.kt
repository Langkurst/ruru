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

    fun open(p: OwnProfile) {
        current.value = ManageUi(
            profile = p,
            title = p.title.take(MAX_TITLE),
            note = p.note.orEmpty().take(MAX_NOTE),
            name = p.name?.takeIf { it.isNotBlank() }?.take(OwnerKeys.MAX_NAME) ?: identity.nickname,
            tags = p.tags.filter { it in LibraryTags.all }.distinct().take(OwnerKeys.MAX_TAGS),
        )
    }

    fun close() {
        current.value = ManageUi()
    }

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
        run(ManageMessage.Saved) {
            api.edit(p.id, OwnerEdit(title = ui.title.trim(), note = ui.note.trim(), name = ui.name.trim(), tags = ui.tags))
            identity.nickname = ui.name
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
        scope.launch {
            try {
                api.delete(p.id)
                current.value = ManageUi()
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                current.update { it.copy(busy = false, message = ManageMessage.Failed(failureOf(e))) }
            }
        }
    }

    private fun run(done: ManageMessage, request: suspend () -> Unit) {
        if (current.value.busy) return
        current.update { it.copy(busy = true, message = null, askDelete = false) }
        scope.launch {
            try {
                request()
                current.update { it.copy(busy = false, message = done) }
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                current.update { it.copy(busy = false, message = ManageMessage.Failed(failureOf(e))) }
            }
        }
    }

    private fun failureOf(e: Exception): OwnerFailure = (e as? OwnerException)?.failure ?: OwnerFailure.OTHER

    companion object {
        const val MAX_TITLE = 80
        const val MAX_NOTE = 280
    }
}
