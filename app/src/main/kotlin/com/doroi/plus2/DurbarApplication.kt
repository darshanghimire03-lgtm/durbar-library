package com.doroi.plus2

import android.app.Application

class DurbarApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        DurbarLibrary.init(this)
    }
}
