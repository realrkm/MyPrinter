package com.myprinter.app

import android.app.Application
import com.myprinter.app.repository.PrinterRepository

class MyPrinterApp : Application() {
    lateinit var repository: PrinterRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = PrinterRepository(this)
    }
}
