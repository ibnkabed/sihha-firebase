package com.ibnkabed.health

import android.content.Context

/** The contest build reads watch data from Android Health Connect. */
fun healthSource(context: Context): HealthSource? = HealthConnectSource(context)
