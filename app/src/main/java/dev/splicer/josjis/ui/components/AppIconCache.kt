package dev.splicer.josjis.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.splicer.josjis.ui.theme.SplicerColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object AppIconBitmapCache {
    val lru = LruCache<String, ImageBitmap>(96)
}

@Composable
fun AppLauncherIcon(
    packageName: String,
    fallbackLabel: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val pal = SplicerColors
    var bitmap by remember(packageName) { mutableStateOf(AppIconBitmapCache.lru.get(packageName)) }

    LaunchedEffect(packageName) {
        if (bitmap == null) {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    val drawable = context.packageManager.getApplicationIcon(packageName)
                    val bmp = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, canvas.width, canvas.height)
                    drawable.draw(canvas)
                    bmp.asImageBitmap()
                }.getOrNull()
            }
            if (loaded != null) {
                AppIconBitmapCache.lru.put(packageName, loaded)
                bitmap = loaded
            }
        }
    }

    val shape = RoundedCornerShape(10.dp)
    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = "$fallbackLabel icon",
            modifier = modifier
                .size(42.dp)
                .clip(shape)
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier
                .size(42.dp)
                .clip(shape)
                .background(pal.elevated)
                .border(1.dp, pal.border, shape)
        ) {
            Text(
                text = fallbackLabel.take(1).uppercase().ifBlank { "?" },
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = pal.cyan
            )
        }
    }
}
