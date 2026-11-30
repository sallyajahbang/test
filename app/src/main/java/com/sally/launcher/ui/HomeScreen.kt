package com.sally.launcher.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.sally.launcher.AppItem

@Composable
fun HomeScreen(
    apps: List<AppItem>,
    onLaunch: (AppItem, Rect) -> Unit,
    modifier: Modifier = Modifier
) {
    val dock = apps.take(4)
    val grid = apps.drop(4).take(12)

    Column(
        modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 24.dp)
    ) {
        Spacer(Modifier.height(24.dp))

        grid.chunked(4).forEach { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                row.forEach { app ->
                    AppIcon(app, onLaunch, Modifier.weight(1f))
                }
            }
        }

        Spacer(Modifier.weight(1f))

        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color.White.copy(alpha = 0.18f))
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            dock.forEach { app ->
                AppIcon(app, onLaunch, Modifier.weight(1f), showLabel = false)
            }
        }
    }
}

@Composable
fun AppIcon(
    app: AppItem,
    onLaunch: (AppItem, Rect) -> Unit,
    modifier: Modifier = Modifier,
    showLabel: Boolean = true
) {
    val bitmap = remember(app.componentName) {
        app.icon.toBitmap(192, 192).asImageBitmap()
    }
    val scale = remember { Animatable(1f) }
    var iconBounds by remember { mutableStateOf(Rect.Zero) }

    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .pointerInput(app.componentName) {
                detectTapGestures(
                    onPress = {
                        scale.animateTo(
                            0.85f,
                            spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium)
                        )
                        tryAwaitRelease()
                        scale.animateTo(
                            1f,
                            spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessLow)
                        )
                    },
                    onTap = { onLaunch(app, iconBounds) }
                )
            },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = app.label,
            modifier = Modifier
                .size(60.dp)
                .onGloballyPositioned { iconBounds = it.boundsInWindow() }
                .clip(RoundedCornerShape(14.dp))
        )
        if (showLabel) {
            Text(
                text = app.label,
                color = Color.White,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(top = 6.dp)
                    .widthIn(max = 72.dp)
            )
        }
    }
}
