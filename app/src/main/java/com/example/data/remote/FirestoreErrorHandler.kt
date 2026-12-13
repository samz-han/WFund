package com.example.data.remote

import android.util.Log
import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

fun handleFirestoreError(
    exception: Exception,
    operationType: OperationType,
    path: String?
) {
    val currentUser = runCatching { Firebase.auth.currentUser }.getOrNull()
    val payload = JSONObject().apply {
        put("error", exception.javaClass.simpleName)
        if (BuildConfig.DEBUG) {
            put("detail", exception.localizedMessage ?: exception.message ?: exception.toString())
        }
        put("operationType", operationType.value)
        put("path", path ?: JSONObject.NULL)
        put(
            "authState",
            JSONObject().apply {
                put("isSignedIn", currentUser != null)
                put("emailVerified", currentUser?.isEmailVerified ?: false)
                put("isAnonymous", currentUser?.isAnonymous ?: false)
                val providerIds = JSONArray()
                currentUser?.providerData?.forEach { info ->
                    providerIds.put(info.providerId)
                }
                put("providerIds", providerIds)
            }
        )
    }
    if (BuildConfig.DEBUG) {
        Log.e("FirestoreError", "Firestore Error: $payload", exception)
    } else {
        Log.e("FirestoreError", "Firestore Error: $payload")
    }
}
