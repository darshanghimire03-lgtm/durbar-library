package com.doroi.plus2.feature.account

import android.content.Context
import android.content.SharedPreferences
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.User
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseUser

data class ContinueProfile(
    val name: String,
    val email: String,
    val photo: String
) {
    val firstName: String
        get() {
            val first = name.trim().substringBefore(" ").trim()
            return if (first.isNotEmpty()) first else email.substringBefore("@")
        }
}

object ContinueAsManager {

    private const val APP_NAME = "continue_as"
    private const val PREFS_NAME = "durbar_continue_as"
    private const val KEY_UID = "uid"
    private const val KEY_NAME = "name"
    private const val KEY_EMAIL = "email"
    private const val KEY_PHOTO = "photo"

    @Volatile
    private var attached = false

    private fun prefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun vaultAuth(context: Context): FirebaseAuth? {
        return try {
            val app = try {
                FirebaseApp.getInstance(APP_NAME)
            } catch (e: IllegalStateException) {
                FirebaseApp.initializeApp(
                    context.applicationContext,
                    FirebaseApp.getInstance().options,
                    APP_NAME
                )
            }
            FirebaseAuth.getInstance(app)
        } catch (e: Exception) {
            null
        }
    }

    fun attach(context: Context) {
        if (attached) return
        attached = true
        val appContext = context.applicationContext
        FirebaseAuth.getInstance().addAuthStateListener { auth ->
            val user = auth.currentUser ?: return@addAuthStateListener
            syncVault(appContext, user)
        }
    }

    private fun syncVault(context: Context, user: FirebaseUser) {
        val vault = vaultAuth(context) ?: return

        FirebaseUtils.userDoc(user.uid).get()
            .addOnSuccessListener { snapshot ->
                if (!snapshot.exists()) return@addOnSuccessListener
                if (FirebaseAuth.getInstance().currentUser?.uid != user.uid) return@addOnSuccessListener

                val profile = snapshot.toObject(User::class.java)
                val name = profile?.fullName.orEmpty()
                val photo = profile?.profileImageUrl.orEmpty()
                val email = profile?.email?.takeIf { it.isNotBlank() } ?: user.email.orEmpty()

                prefs(context).edit()
                    .putString(KEY_UID, user.uid)
                    .putString(KEY_NAME, name)
                    .putString(KEY_EMAIL, email)
                    .putString(KEY_PHOTO, photo)
                    .apply()

                if (vault.currentUser?.uid != user.uid) {
                    vault.updateCurrentUser(user)
                }
            }
    }

    fun savedProfile(context: Context): ContinueProfile? {
        val vaultUser = vaultAuth(context)?.currentUser ?: return null
        val sp = prefs(context)
        if (sp.getString(KEY_UID, null) != vaultUser.uid) return null

        val name = sp.getString(KEY_NAME, "").orEmpty()
        val email = sp.getString(KEY_EMAIL, "").orEmpty()
        val photo = sp.getString(KEY_PHOTO, "").orEmpty()
        if (name.isBlank() && email.isBlank()) return null

        return ContinueProfile(name, email, photo)
    }

    fun hasSavedAccount(context: Context): Boolean = savedProfile(context) != null

    fun signIn(context: Context, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val vaultUser = vaultAuth(context)?.currentUser
        if (vaultUser == null || prefs(context).getString(KEY_UID, null) != vaultUser.uid) {
            forget(context)
            onError("No saved account on this device")
            return
        }

        vaultUser.getIdToken(true).addOnCompleteListener { tokenTask ->
            if (!tokenTask.isSuccessful) {
                val error = tokenTask.exception
                if (error is FirebaseAuthInvalidUserException || error is FirebaseAuthInvalidCredentialsException) {
                    forget(context)
                    onError("Session expired. Please log in with your password.")
                } else {
                    onError("Network error. Check your connection.")
                }
                return@addOnCompleteListener
            }

            FirebaseAuth.getInstance().updateCurrentUser(vaultUser)
                .addOnCompleteListener { updateTask ->
                    if (updateTask.isSuccessful) {
                        onSuccess()
                    } else {
                        onError(updateTask.exception?.message ?: "Sign-in failed")
                    }
                }
        }
    }

    fun forget(context: Context) {
        vaultAuth(context)?.signOut()
        prefs(context).edit().clear().apply()
    }
}