package com.tiagomaia.teclastm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {

    private external fun nativeInitEngine()
    private external fun nativeNoteOn(note: Int, velocity: Int)
    private external fun nativeNoteOff(note: Int)

    companion object {
        init {
            System.loadLibrary("teclastm")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nativeInitEngine()

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    StageScreen(
                        onNoteOn = { note -> nativeNoteOn(note, 100) },
                        onNoteOff = { note -> nativeNoteOff(note) }
                    )
                }
            }
        }
    }
}

@Composable
private fun StageScreen(
    onNoteOn: (Int) -> Unit,
    onNoteOff: (Int) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "TECLAS-TM",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(bottom = 16.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(60 to "C4", 62 to "D4", 64 to "E4", 67 to "G4").forEach { (note, label) ->
                Button(
                    onClick = {
                        onNoteOn(note)
                        onNoteOff(note)
                    }
                ) {
                    Text(label)
                }
            }
        }
    }
}
