package com.example.core

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

enum class DebugSecretSource {
    LAUNCH_INTENT,
    LOCAL_STORE,
    NOT_GENERATED
}

sealed interface DebugVerificationState {
    data object Idle : DebugVerificationState
    data object Checking : DebugVerificationState
    data object Verified : DebugVerificationState
    data class Rejected(val message: String) : DebugVerificationState
}

data class DebugAppCheckSnapshot(
    val secret: String? = null,
    val source: DebugSecretSource = DebugSecretSource.NOT_GENERATED,
    val verificationState: DebugVerificationState = DebugVerificationState.Idle,
    val lastUpdatedMillis: Long = 0L
)

object DebugAppCheckStore {
    private val _state = MutableStateFlow(DebugAppCheckSnapshot())
    val state: StateFlow<DebugAppCheckSnapshot> = _state.asStateFlow()

    private var activePrefs: SharedPreferences? = null
    private var loadedFromIntent: Boolean = false

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == DEBUG_SECRET_KEY) {
            val updatedSecret = prefs.getString(DEBUG_SECRET_KEY, null)?.takeIf { it.isNotBlank() }
            if (updatedSecret != null) {
                val current = _state.value
                _state.value = current.copy(
                    secret = updatedSecret,
                    source = if (loadedFromIntent) DebugSecretSource.LAUNCH_INTENT else DebugSecretSource.LOCAL_STORE,
                    lastUpdatedMillis = System.currentTimeMillis()
                )
            }
        }
    }

    internal fun attachPreferences(prefs: SharedPreferences, fromIntent: Boolean) {
        if (fromIntent) {
            loadedFromIntent = true
        }
        if (activePrefs !== prefs) {
            activePrefs?.unregisterOnSharedPreferenceChangeListener(prefsListener)
            activePrefs = prefs
            prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        }
        syncFromPrefs(prefs)
    }

    internal fun updateVerification(verificationState: DebugVerificationState) {
        _state.value = _state.value.copy(
            verificationState = verificationState,
            lastUpdatedMillis = System.currentTimeMillis()
        )
    }

    internal fun syncFromPrefs(prefs: SharedPreferences? = activePrefs) {
        val secret = prefs?.getString(DEBUG_SECRET_KEY, null)?.takeIf { it.isNotBlank() }
        val source = when {
            secret == null -> DebugSecretSource.NOT_GENERATED
            loadedFromIntent -> DebugSecretSource.LAUNCH_INTENT
            else -> DebugSecretSource.LOCAL_STORE
        }
        _state.value = _state.value.copy(
            secret = secret,
            source = source,
            lastUpdatedMillis = System.currentTimeMillis()
        )
    }

    fun refresh(context: Context) {
        try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            val persistenceKey = FirebaseApp.getInstance().persistenceKey
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )
            attachPreferences(prefs, fromIntent = false)
            updateVerification(DebugVerificationState.Checking)

            FirebaseAppCheck.getInstance().getAppCheckToken(false)
                .addOnSuccessListener {
                    syncFromPrefs(prefs)
                    updateVerification(DebugVerificationState.Verified)
                }
                .addOnFailureListener { e ->
                    syncFromPrefs(prefs)
                    val detail = e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Debug token was rejected by Firebase App Check."
                    updateVerification(DebugVerificationState.Rejected(detail))
                }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to refresh App Check debug token status", e)
            updateVerification(
                DebugVerificationState.Rejected(
                    e.localizedMessage?.takeIf { it.isNotBlank() }
                        ?: "Unable to read App Check status."
                )
            )
        }
    }
}

internal fun installVariantAppCheckProvider(context: Context, intent: Intent?) {
    val persistenceKey = FirebaseApp.getInstance().persistenceKey
    val prefs = context.getSharedPreferences(
        "$DEBUG_STORE_PREFIX$persistenceKey",
        Context.MODE_PRIVATE
    )

    val debugTokenFromIntent = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
    val loadedFromIntent = !debugTokenFromIntent.isNullOrEmpty()
    if (loadedFromIntent) {
        // Synchronous commit guarantees the secret is persisted before DebugAppCheckProviderFactory reads it.
        prefs.edit()
            .putString(DEBUG_SECRET_KEY, debugTokenFromIntent)
            .commit()
        Log.d(TAG, "App Check debug secret loaded from launch Intent.")
    } else {
        Log.w(TAG, "No debug token found in Intent extra; Firebase will use/generate a local debug secret.")
    }

    DebugAppCheckStore.attachPreferences(prefs, fromIntent = loadedFromIntent)
    DebugAppCheckStore.updateVerification(DebugVerificationState.Checking)

    val appCheck = FirebaseAppCheck.getInstance()
    appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    Log.d(TAG, "DebugAppCheckProviderFactory installed (debug build).")

    // Trigger token generation early so the debug secret is persisted immediately on launch.
    appCheck.getAppCheckToken(false)
        .addOnSuccessListener {
            DebugAppCheckStore.syncFromPrefs(prefs)
            DebugAppCheckStore.updateVerification(DebugVerificationState.Verified)
            Log.d(TAG, "App Check debug token verified.")
        }
        .addOnFailureListener { e ->
            DebugAppCheckStore.syncFromPrefs(prefs)
            val storedSecret = prefs.getString(DEBUG_SECRET_KEY, null)
            val detail = e.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Debug token was rejected by Firebase App Check."
            DebugAppCheckStore.updateVerification(DebugVerificationState.Rejected(detail))
            Log.e(
                TAG,
                "App Check debug token rejected. Register the debug secret in Firebase Console " +
                    "(App Check > Apps > Manage debug tokens). " +
                    "Find it in Logcat under tag 'DebugAppCheckProvider' or below.",
                e
            )
            if (!storedSecret.isNullOrBlank()) {
                Log.i(TAG, "Current App Check debug token: $storedSecret")
            }
        }
}
