package com.example.ui.navigation

import kotlinx.serialization.Serializable

@Serializable
data object HomeRoute

@Serializable
data object HistoryRoute

@Serializable
data object FileDetailsRoute

@Serializable
data object CoverEditorRoute

@Serializable
data object MetadataEditRoute

@Serializable
data object ProcessingRoute

@Serializable
data object VideoHomeRoute

@Serializable
data class VideoItemConfigRoute(val itemId: String)

@Serializable
data class VideoCoverCropRoute(val itemId: String, val startInPreview: Boolean = false)

@Serializable
data object VideoProgressRoute

@Serializable
data object VideoResultsRoute

@Serializable
data object QualitySettingsRoute
