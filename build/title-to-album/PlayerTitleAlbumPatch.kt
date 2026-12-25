package app.morphe.patches.music.interaction.titlealbum

import app.morphe.patcher.patch.patch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import app.morphe.patches.music.video.information.VideoIdFingerprint
import app.morphe.util.addInstructionsToEnd

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/PlayerTitleAlbumPatch;"

@Suppress("unused")
val playerTitleAlbumPatch = patch(
    name = "Player title opens album",
    description = "Tap the song title in the player to open its album, single or EP."
) {
    // Do not depend on musicVideoInformationPatch: that patch is already present in the
    // main Morphe source and bundling it here creates a second copy of its seek interface.
    dependsOn(sharedExtensionPatch)
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)
    execute {
        // The matched method receives (player response model, video ID). Hook the ID
        // directly, without installing the full VideoInformation patch a second time.
        VideoIdFingerprint.method.addInstructionsToEnd(
            "invoke-static { p2 }, $EXTENSION_CLASS->onVideoId(Ljava/lang/String;)V"
        )
    }
}
