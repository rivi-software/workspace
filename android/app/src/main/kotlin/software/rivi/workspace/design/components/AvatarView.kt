package software.rivi.workspace.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import software.rivi.workspace.design.Theme

/**
 * A person's initials on a disc whose hue follows their name, lighter on a light page and darker on a dark one, as the
 * console's `Avatar`. The initials keep to the disc whatever the font size, since the disc does not grow. TalkBack
 * reads the name, unless [described] is false because the row around it already says it.
 */
@Composable
fun AvatarView(name: String, modifier: Modifier = Modifier, size: Dp = 32.dp, described: Boolean = true) {
    val dark = Theme.colors.dark
    val hue = Avatars.hue(name)
    val fontScale = LocalDensity.current.fontScale
    Box(
        modifier
            .size(size)
            .background(Color.hsv(hue, 0.35f, if (dark) 0.3f else 0.95f), CircleShape)
            .clearAndSetSemantics { if (described) contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            Avatars.initials(name),
            color = Color.hsv(hue, 0.45f, if (dark) 0.9f else 0.4f),
            fontSize = (size.value * 0.4f / fontScale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

/** The avatar's arithmetic, apart from Compose so it is tested. */
object Avatars {
    /** The first letters of the first two words, upper case; "?" for a name without letters. */
    fun initials(name: String): String {
        val letters = name.split(" ").filter { it.isNotEmpty() }.take(2).map { it.substring(0, it.offsetByCodePoints(0, 1)) }
        return if (letters.isEmpty()) "?" else letters.joinToString("").uppercase()
    }

    /** The hue in degrees, from the djb2 hash of the name's UTF-8 bytes, the same as the iPhone app's. */
    fun hue(name: String): Float {
        var hash = 5381u
        for (byte in name.encodeToByteArray()) hash = hash * 33u + byte.toUByte().toUInt()
        return (hash % 360u).toFloat()
    }
}
