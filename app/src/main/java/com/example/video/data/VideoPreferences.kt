package com.example.video.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.video.model.SaveFolderConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.videoSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ghilaf_video_settings",
)

class VideoPreferences(private val context: Context) {

    private val folderUriKey = stringPreferencesKey("save_folder_tree_uri")
    private val folderNameKey = stringPreferencesKey("save_folder_display_name")

    val saveFolder: Flow<SaveFolderConfig> = context.videoSettingsDataStore.data.map { prefs ->
        SaveFolderConfig(
            treeUriString = prefs[folderUriKey],
            displayName = prefs[folderNameKey],
        )
    }

    suspend fun setSaveFolder(treeUriString: String?, displayName: String?) {
        context.videoSettingsDataStore.edit { prefs ->
            if (treeUriString.isNullOrBlank()) {
                prefs.remove(folderUriKey)
                prefs.remove(folderNameKey)
            } else {
                prefs[folderUriKey] = treeUriString
                if (displayName.isNullOrBlank()) {
                    prefs.remove(folderNameKey)
                } else {
                    prefs[folderNameKey] = displayName
                }
            }
        }
    }
}
