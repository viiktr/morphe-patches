package app.morphe.patches.music.interaction.titlealbum

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.addPatchInterface
import app.morphe.patches.music.layout.hide.flyoutmenu.MenuItemIconFingerprint
import app.morphe.patches.music.misc.extension.sharedExtensionPatch
import app.morphe.patches.music.misc.playservice.is_9_39_or_greater
import app.morphe.patches.music.misc.playservice.versionCheckPatch
import app.morphe.patches.music.layout.miniplayer.MppWatchWhileLayoutFingerprint
import app.morphe.patches.all.misc.resources.addResourcesPatch
import app.morphe.patches.youtube.interaction.downloads.ResolveCommandFingerprint
import app.morphe.patches.music.shared.Constants.COMPATIBILITY_YOUTUBE_MUSIC
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/music/patches/PlayerTitleAlbumPatch;"
private const val NATIVE_RESOLVER_INTERFACE =
    "Lapp/morphe/extension/music/patches/PlayerTitleAlbumPatch\$NativeCommandResolver;"
private const val TITLE_CONTAINER_TAG = "morphe_player_title_album_container"

@Suppress("unused")
val playerTitleAlbumPatch = patch(
    name = "Player title opens album",
    description = "Tap the song title in the player to open its album, single or EP."
) {
    // Implement a patch-local resolver interface. This passes the original protobuf object
    // directly to YouTube Music's resolver and deliberately avoids FixProtoLibraryPatch.
    dependsOn(
        sharedExtensionPatch,
        versionCheckPatch,
        addResourcesPatch
    )
    compatibleWith(COMPATIBILITY_YOUTUBE_MUSIC)

    execute {
        val resolveMethod = ResolveCommandFingerprint.method
        val commandType = resolveMethod.parameterTypes.first().toString()

        ResolveCommandFingerprint.classDef.addPatchInterface(
            NATIVE_RESOLVER_INTERFACE,
            "patch_resolveNativeCommand",
            """
                check-cast p1, $commandType
                new-instance v0, Ljava/util/HashMap;
                invoke-direct { v0 }, Ljava/util/HashMap;-><init>()V
                invoke-virtual { p0, p1, v0 }, $resolveMethod
                return-void
            """
        )
        resolveMethod.addInstruction(
            0,
            "invoke-static { p0 }, $EXTENSION_CLASS->setNativeCommandResolver($NATIVE_RESOLVER_INTERFACE)V"
        )

        // Install the title listener as soon as the player layout is inflated. Previously
        // this only happened while binding the three-dot menu, so a normal title tap did nothing.
        MppWatchWhileLayoutFingerprint.method.addInstruction(
            0,
            "invoke-static { p0 }, $EXTENSION_CLASS->installTitleHook(Landroid/view/View;)V"
        )

        // Capture the real Go to album menu command from its native ALBUM icon row.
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
