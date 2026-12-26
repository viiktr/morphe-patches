package app.morphe.patches.music.interaction.titlealbum

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patches.music.layout.hide.flyoutmenu.MenuItemIconFingerprint
import app.morphe.patches.music.misc.command.commandResolverHookPatch
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.misc.playservice.is_9_39_or_greater
import app.morphe.patches.music.misc.playservice.versionCheckPatch
import app.morphe.patches.shared.misc.resources.addResourcesPatch
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/PlayerTitleAlbumPatch;"
private const val TITLE_CONTAINER_TAG = "morphe_player_title_album_container"

@Suppress("unused")
val playerTitleAlbumPatch = patch(
    name = "Player title opens album",
    description = "Tap the song title in the player to open its album, single or EP."
) {
    // Include the native command resolver without the video-information patch. The latter
    // caused a duplicate injected seek method when combined with other Morphe patches.
    dependsOn(
        sharedExtensionPatch,
        commandResolverHookPatch,
        versionCheckPatch,
        addResourcesPatch
    )
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        // The native menu item uses the ALBUM icon. Capture its own serialized navigation
        // endpoint after the app resolves the icon enum; no URL or endpoint is synthesized.
        val matches = MenuItemIconFingerprint.instructionMatches
        val menuItemRendererField = matches[1].fieldReference
        val iconEnumCall = matches[5]

        MenuItemIconFingerprint.method.apply {
            val enumResultRegister = getInstruction<OneRegisterInstruction>(
                iconEnumCall.index + 1
            ).registerA
            addInstructions(
                iconEnumCall.index + 2,
                """
                    iget-object t0, p0, $menuItemRendererField
                    invoke-static { t0, v$enumResultRegister }, $EXTENSION_CLASS->captureAlbumCommand(Ljava/lang/Object;Ljava/lang/Enum;)V
                """
            )
        }

        val playerLayouts = mutableListOf("res/layout/watch_while_layout.xml")
        if (is_9_39_or_greater) {
            // The server can defer the player and inflate this alternate layout.
            playerLayouts += "res/layout/watch_while_layout_player.xml"
        }

        playerLayouts.forEach { playerLayout ->
            resourceXml(playerLayout).use { layout ->
                val container = layout.elementByAttributeOrNull(
                    "android:id",
                    "@id/title_and_artist_container"
                ) ?: layout.elementByAttribute("android:id", "@id/current_song_view")
                container.setAttribute("android:tag", TITLE_CONTAINER_TAG)
            }
        }
    }
}
