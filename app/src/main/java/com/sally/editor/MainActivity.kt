package com.sally.editor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SallyTheme {
                val backdrop = rememberBlurBackdrop()
                CompositionLocalProvider(LocalBlurBackdrop provides backdrop) {
                    val openId = vm.currentId
                    BackHandler(enabled = openId != null) { vm.closeProject() }

                    if (openId == null) {
                        HomeScreen(vm = vm, onOpen = { vm.openProject(it) })
                    } else {
                        val project = vm.current
                        if (project != null) {
                            EditorScreen(vm = vm, project = project)
                        }
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        vm.saveCurrent()
    }
}
