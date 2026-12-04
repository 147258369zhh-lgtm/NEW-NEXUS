package io.github.mangi.nexo.ui.screens.skills

import android.content.SharedPreferences

internal data class WorkshopEditBase(val skillId: String, val revision: String, val recipeUpdatedAt: Long?)

internal data class WorkshopDraft(val base: WorkshopEditBase, val name: String?, val body: String)

/** One saved-state owner per workshop, so separate activities cannot replace each other's drafts. */
internal class WorkshopDraftStore(private val prefs: SharedPreferences, session: String) {
    private val id = "$session.id"
    private val revision = "$session.revision"
    private val updatedAt = "$session.updatedAt"
    private val name = "$session.name"
    private val body = "$session.body"

    fun write(draft: WorkshopDraft) {
        val editor = prefs.edit().putString(id, draft.base.skillId).putString(revision, draft.base.revision)
            .putString(name, draft.name).putString(body, draft.body)
        val stamp = draft.base.recipeUpdatedAt
        if (stamp == null) editor.remove(updatedAt) else editor.putLong(updatedAt, stamp)
        editor.apply()
    }

    fun restore(current: WorkshopEditBase?): WorkshopDraft? {
        val storedId = prefs.getString(id, null) ?: return null
        val stamp = if (prefs.contains(updatedAt)) prefs.getLong(updatedAt, 0L) else null
        val text = prefs.getString(body, null)
        if (current == null || current.skillId != storedId || current.revision != prefs.getString(revision, null) ||
            current.recipeUpdatedAt != stamp || text == null) {
            clear()
            return null
        }
        return WorkshopDraft(current, prefs.getString(name, null), text)
    }

    fun clear() {
        prefs.edit().remove(id).remove(revision).remove(updatedAt).remove(name).remove(body).apply()
    }
}
