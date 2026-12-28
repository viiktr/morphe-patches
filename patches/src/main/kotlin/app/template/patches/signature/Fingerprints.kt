package app.template.patches.signature

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.InstructionLocation.MatchAfterImmediately
import app.morphe.patcher.fieldAccess
import app.morphe.patcher.methodCall
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode

/** Identifies the artist header presenter by its stable, unobfuscated class-name string. */
object ImmersiveHeaderClassFingerprint : Fingerprint(
    name = "<clinit>",
    filters = listOf(
        string("com/google/android/apps/youtube/music/ui/presenter/MusicImmersiveHeaderPresenter")
    )
)

/** Locates the large artist title's setText call in the immersive header presenter. */
object ArtistTitleFingerprint : Fingerprint(
    classFingerprint = ImmersiveHeaderClassFingerprint,
    returnType = "V",
    parameters = listOf("L", "Ljava/lang/Object;"),
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Landroid/widget/TextView;"),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("Landroid/widget/TextView;", "Ljava/lang/CharSequence;"),
            location = MatchAfterImmediately()
        ),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            type = "Landroid/widget/TextView;",
            location = MatchAfterImmediately()
        ),
        methodCall(
            definingClass = "Landroid/widget/TextView;",
            name = "setText",
            location = MatchAfterImmediately()
        ),
        string("isSideloadedContext", location = MatchAfterImmediately())
    )
)

/** Some artist pages use the visual header, which sets its title the same way. */
object VisualHeaderClassFingerprint : Fingerprint(
    name = "<clinit>",
    filters = listOf(
        string("com/google/android/apps/youtube/music/ui/presenter/MusicVisualHeaderPresenter")
    )
)

object VisualArtistTitleFingerprint : Fingerprint(
    classFingerprint = VisualHeaderClassFingerprint,
    returnType = "V",
    parameters = listOf("L", "Ljava/lang/Object;"),
    filters = listOf(
        fieldAccess(opcode = Opcode.IGET_OBJECT, type = "Landroid/widget/TextView;"),
        methodCall(
            opcode = Opcode.INVOKE_STATIC,
            parameters = listOf("Landroid/widget/TextView;", "Ljava/lang/CharSequence;"),
            location = MatchAfterImmediately()
        ),
        fieldAccess(
            opcode = Opcode.IGET_OBJECT,
            type = "Landroid/widget/TextView;",
            location = MatchAfterImmediately()
        ),
        methodCall(
            definingClass = "Landroid/widget/TextView;",
            name = "setText",
            location = MatchAfterImmediately()
        ),
        string("isSideloadedContext", location = MatchAfterImmediately())
    )
)
