package com.jobhunter2.app.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable
sealed interface Screen : NavKey

@Serializable
data object Applications : Screen

@Serializable
data object Profile : Screen

@Serializable
data object Paste : Screen
