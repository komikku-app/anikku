package eu.kanade.tachiyomi.data.track.anilist.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class ALMediaListCollectionResult(
    val data: ALMediaListCollection,
)

@Serializable
data class ALMediaListCollection(
    @SerialName("MediaListCollection")
    val mediaListCollection: ALMediaListData,
)

@Serializable
data class ALMediaListData(
    val lists: List<ALList>,
)

@Serializable
data class ALList(
    val name: String,
    val entries: List<ALUserListItem>,
)
