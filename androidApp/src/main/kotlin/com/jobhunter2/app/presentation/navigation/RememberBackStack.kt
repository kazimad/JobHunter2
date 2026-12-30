package com.jobhunter2.app.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.rememberSerializable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.savedstate.compose.serialization.serializers.SnapshotStateListSerializer
import com.jobhunter2.app.presentation.navigation.Screen

/** Survives a rotation and the death of the process. The library has its own one, but only for screens that know the library. */
@Composable
fun rememberBackStack(first: Screen): SnapshotStateList<Screen> =
    rememberSerializable(serializer = SnapshotStateListSerializer(Screen.serializer())) { mutableStateListOf(first) }
