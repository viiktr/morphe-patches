package app.morphe.patches.music.interaction.titlealbum

import app.morphe.patcher.patch.patch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.music.video.information.musicVideoIdHook
import app.morphe.patches.music.video.information.musicVideoInformationPatch

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/PlayerTitleAlbumPatch;"

@Suppress("unused")
val playerTitleAlbumPatch = patch(
    name = "Player title opens album",
    description = "Tap the song title in the player to open its album, single or EP."
) {
    dependsOn(sharedExtensionPatch, musicVideoInformationPatch)
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)
    execute {
        musicVideoIdHook("$EXTENSION_CLASS->onVideoId(Ljava/lang/String;)V")
    }
}
