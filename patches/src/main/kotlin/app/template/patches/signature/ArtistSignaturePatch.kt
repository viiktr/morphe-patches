package app.template.patches.signature

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c

private const val EXTENSION_CLASS = "Lapp/template/extension/ArtistSignaturePatch;"

@Suppress("unused")
val artistSignaturePatch = patch(
    name = "Apple artist logos and signatures",
    description = "Uses an Apple Music artist logo first, then a handwritten signature; keeps the original title if neither is available.",
    default = true
) {
    compatibleWith(
        Compatibility(
            name = "YouTube Music",
            packageName = "com.google.android.apps.youtube.music",
            apkFileType = ApkFileType.APK,
            appIconColor = 0xFF0033,
            targets = listOf(AppTarget(version = "9.51.51", minSdk = 28, isExperimental = true))
        )
    )

    extendWith("extensions/extension.mpe")

    execute {
        listOf(ArtistTitleFingerprint, VisualArtistTitleFingerprint).forEach {
            val titleView = it.method
                .getInstruction<TwoRegisterInstruction>(it.instructionMatches[0].index).registerA
            val setTextIndex = it.instructionMatches[3].index
            // For invoke-virtual TextView.setText(CharSequence), registerD is the text argument.
            val text = it.method.getInstruction<Instruction35c>(setTextIndex).registerD

            it.method.addInstruction(
                setTextIndex + 1,
                "invoke-static { v$titleView, v$text }, " +
                    "$EXTENSION_CLASS->onArtistTitle(Landroid/widget/TextView;Ljava/lang/CharSequence;)V"
            )
        }
    }
}
