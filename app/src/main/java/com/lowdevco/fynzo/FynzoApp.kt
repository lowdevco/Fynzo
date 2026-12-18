package com.lowdevco.fynzo

import android.app.Application
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import com.lowdevco.fynzo.data.FynzoDatabase

class FynzoApp : Application() {
    val db by lazy { FynzoDatabase.build(this) }
}

/** The app's database, for ViewModel factories. */
val CreationExtras.db: FynzoDatabase get() = (this[APPLICATION_KEY] as FynzoApp).db
