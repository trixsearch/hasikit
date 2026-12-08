package com.trixsearch.hasikit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * v1.1.3 glass morphism kit (MovieDex reference):
 *
 * HasikitTopBar — ONE shared top bar for the three main screens
 * (Hasikit/Home, Library, Settings). MovieDex paddings exactly:
 *   status-bar inset + 8dp top, 12dp bottom, 16dp horizontal.
 * Because every screen uses the SAME composable, the title sits at the SAME
 * distance from the top of the screen and from the content below on all
 * three screens (request: "I want them equally distance in all the three
 * screens").
 *
 * GlassSurface — translucent rounded panel + hairline border, the glass
 * morphism card look.
 */

/** Glass panel — translucent surface + hairline border + soft shadow. */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Int = 16,
    alpha: Float = 0.62f,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier
            .border(
                width = 0.8.dp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f),
                shape = RoundedCornerShape(cornerRadius.dp)
            ),
        shape = RoundedCornerShape(cornerRadius.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = alpha),
        shadowElevation = 8.dp,
        content = content
    )
}

/**
 * Shared top bar for Home / Library / Settings.
 *
 * @param title screen title (already translated by the caller)
 * @param icon leading icon
 * @param trailing optional right-side actions
 */
@Composable
fun HasikitTopBar(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background.copy(alpha = 0.96f),
                        MaterialTheme.colorScheme.background.copy(alpha = 0.90f),
                        MaterialTheme.colorScheme.background.copy(alpha = 0.0f)
                    )
                )
            )
            .statusBarsPadding()
            // MovieDex _buildAppBar paddings — identical on every screen
            .padding(top = 8.dp, start = 16.dp, end = 16.dp, bottom = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(Modifier.weight(1f))
            trailing()
        }
    }
}
