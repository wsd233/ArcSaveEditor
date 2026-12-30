package moe.wsd.arcsave.ui.navigation

import io.github.suqi8.coui.kmp.nav.core.NavKey
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("moe.wsd.arcsave.Route")
sealed interface Route : NavKey {
    val serial: Long

    @Serializable
    @SerialName("moe.wsd.arcsave.Route.Main")
    data class Main(override val serial: Long = 0) : Route

    @Serializable
    @SerialName("moe.wsd.arcsave.Route.AddGame")
    data class AddGame(override val serial: Long) : Route

    @Serializable
    @SerialName("moe.wsd.arcsave.Route.Games")
    data class Games(override val serial: Long) : Route

    @Serializable
    @SerialName("moe.wsd.arcsave.Route.Backups")
    data class Backups(override val serial: Long) : Route

    @Serializable
    @SerialName("moe.wsd.arcsave.Route.Merge")
    data class Merge(override val serial: Long) : Route

    @Serializable
    @SerialName("moe.wsd.arcsave.Route.MergeReview")
    data class MergeReview(val manual: Boolean, override val serial: Long) : Route

    @Serializable
    @SerialName("moe.wsd.arcsave.Route.MergeSource")
    data class MergeSource(val slotA: Boolean, override val serial: Long) : Route

    @Serializable
    @SerialName("moe.wsd.arcsave.Route.Song")
    data class Song(val songId: String, override val serial: Long) : Route
}
