package com.example.core

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(exception: Throwable, operationType: OperationType, path: String?): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val isSignedIn = try {
        FirebaseAuth.getInstance().currentUser != null
    } catch (_: Exception) {
        false
    }

    val sanitizedPath = path?.replace(Regex("users/[^/]+"), "users/<user>")

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.javaClass.simpleName)
        put("operationType", operationType.value)
        put("path", sanitizedPath)
        put("isSignedIn", isSignedIn)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}
