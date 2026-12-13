package com.example.data.remote

import android.content.Context
import android.util.Log
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

object AmanahFirebase {
    fun ensureInitialized(context: Context): Boolean {
        return try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context.applicationContext) != null
            } else {
                true
            }
        } catch (e: Exception) {
            Log.w("AmanahFirebase", "FirebaseApp init unavailable: ${e.message}")
            false
        }
    }

    fun getAuth(context: Context): FirebaseAuth? {
        if (!ensureInitialized(context)) return null
        return runCatching { Firebase.auth }.getOrNull()
    }

    fun getFirestore(context: Context): FirebaseFirestore? {
        if (!ensureInitialized(context)) return null
        return runCatching {
            val dbId = context.applicationContext.getString(R.string.firestore_database_id)
            FirebaseFirestore.getInstance(dbId)
        }.getOrNull()
    }
}
