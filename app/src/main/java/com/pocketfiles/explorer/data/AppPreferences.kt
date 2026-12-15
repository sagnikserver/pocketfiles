package com.pocketfiles.explorer.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getThemeMode(): ThemeMode {
        val raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name)
        return ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
    }

    fun getSortField(): SortField {
        val raw = prefs.getString(KEY_SORT_FIELD, SortField.NAME.name)
        return SortField.entries.firstOrNull { it.name == raw } ?: SortField.NAME
    }

    fun setSortField(field: SortField) {
        prefs.edit().putString(KEY_SORT_FIELD, field.name).apply()
    }

    fun isSortAscending(): Boolean = prefs.getBoolean(KEY_SORT_ASCENDING, true)

    fun setSortAscending(ascending: Boolean) {
        prefs.edit().putBoolean(KEY_SORT_ASCENDING, ascending).apply()
    }

    fun getGitHubRepo(): String = prefs.getString(KEY_GITHUB_REPO, "")?.trim().orEmpty()

    fun setGitHubRepo(repo: String) {
        prefs.edit().putString(KEY_GITHUB_REPO, repo.trim()).apply()
    }

    fun getGrantedFolders(): List<GrantedFolder> {
        val raw = prefs.getString(KEY_GRANTED_FOLDERS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val uri = obj.optString("uri")
                    if (uri.isNotBlank()) {
                        add(
                            GrantedFolder(
                                uriString = uri,
                                label = obj.optString("label").ifBlank { "Folder" },
                                addedAtMs = obj.optLong("addedAt", 0L)
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveGrantedFolder(uriString: String, label: String) {
        val current = getGrantedFolders().toMutableList()
        val existingIdx = current.indexOfFirst { it.uriString == uriString }
        val entry = GrantedFolder(
            uriString = uriString,
            label = label,
            addedAtMs = if (existingIdx >= 0) current[existingIdx].addedAtMs else System.currentTimeMillis()
        )
        if (existingIdx >= 0) {
            current[existingIdx] = entry
        } else {
            current.add(entry)
        }
        persistGrantedFolders(current)
    }

    fun removeGrantedFolder(uriString: String) {
        val filtered = getGrantedFolders().filterNot { it.uriString == uriString }
        persistGrantedFolders(filtered)
    }

    private fun persistGrantedFolders(folders: List<GrantedFolder>) {
        val array = JSONArray()
        for (folder in folders) {
            array.put(
                JSONObject().apply {
                    put("uri", folder.uriString)
                    put("label", folder.label)
                    put("addedAt", folder.addedAtMs)
                }
            )
        }
        prefs.edit().putString(KEY_GRANTED_FOLDERS, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "pocketfiles_prefs"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_SORT_FIELD = "sort_field"
        private const val KEY_SORT_ASCENDING = "sort_ascending"
        private const val KEY_GITHUB_REPO = "github_repo"
        private const val KEY_GRANTED_FOLDERS = "granted_folders"
    }
}
