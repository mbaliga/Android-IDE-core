package dev.fonebrew.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.asystemofcells.hyle.theme.HyleRoles
import com.asystemofcells.hyle.theme.LocalHyleRoles
import com.asystemofcells.hyle.theme.darkHyleRoles
import com.asystemofcells.hyle.theme.lightHyleRoles

/** Work done on this phone. */
val Radium = Color(0xFFCCEC75)

/** Work done somewhere else. */
val Alien = Color(0xFF3ED4FF)

/** Hyle's roles with the owner's two provenance colours; light keeps Hyle's own darker inks, which
 *  are the ones that reach text contrast on a light ground. */
fun fonebrewRoles(dark: Boolean): HyleRoles =
    if (dark) darkHyleRoles().copy(nativeText = Radium, cloudText = Alien) else lightHyleRoles()

/**
 * Where a model runs, in one mark: a filled disc is this phone, an open ring is the cloud. The shape
 * carries it without colour, and the words beside it say it again.
 */
@Composable
fun ModelMark(cloud: Boolean, modifier: Modifier = Modifier, size: Dp = 9.dp) {
    val roles = LocalHyleRoles.current
    Box(
        modifier.size(size).then(
            if (cloud) Modifier.border(2.dp, roles.cloudText, CircleShape)
            else Modifier.background(roles.nativeText, CircleShape),
        ),
    )
}
