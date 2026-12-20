package com.example.pz10

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.example.pz10.ui.GalleryScreen
import com.example.pz10.ui.theme.GalleryTheme

/** Единственная Activity приложения: показывает экран галереи. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GalleryTheme {
                GalleryScreen()
            }
        }
    }
}
