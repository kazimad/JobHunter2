package com.jobhunter2.app

import java.util.TimeZone

private val own = TimeZone.getDefault()

actual fun setTimeZone(id: String?) = TimeZone.setDefault(if (id == null) own else TimeZone.getTimeZone(id))
