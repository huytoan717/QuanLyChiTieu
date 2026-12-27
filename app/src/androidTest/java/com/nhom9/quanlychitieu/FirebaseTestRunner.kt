package com.nhom9.quanlychitieu

import androidx.test.runner.AndroidJUnitRunner
import androidx.test.platform.app.InstrumentationRegistry
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings

class FirebaseTestRunner : AndroidJUnitRunner() {
    override fun onStart() {
        val arguments = InstrumentationRegistry.getArguments()
        if (arguments.getString("cleanupFixture") == "true") {
            val email = FirebaseAuth.getInstance().currentUser?.email
            check(email == null || (email.startsWith("fixture-") && email.endsWith("@example.test"))) {
                "Refusing to sign out an account not created by the UI test fixture"
            }
            runOnMainSync {
                com.nhom9.quanlychitieu.data.AuthRepository.logout(targetContext)
                check(FirebaseAuth.getInstance().currentUser == null)
                targetContext.startActivity(android.content.Intent(targetContext,
                    com.nhom9.quanlychitieu.ui.auth.LoginActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            waitForIdleSync()
            // Let Firebase's asynchronous Preferences write finish before instrumentation exits.
            android.os.SystemClock.sleep(1500)
            finish(android.app.Activity.RESULT_OK, android.os.Bundle().apply {
                putString("cleanupContext", FirebaseApp.getInstance().applicationContext.packageName)
                putBoolean("fixtureWasSignedIn", email != null)
            })
            return
        }
        val liveProject = arguments.getString("liveFirebaseProject")
        if (liveProject != null) {
            // Chỉ các bài kiểm tra riêng này được phép dùng Firebase thật.
            check(liveProject == FirebaseApp.getInstance().options.projectId)
            check(requireNotNull(arguments.getString("class")) in setOf(
                LiveFirebaseAuthTest::class.java.name, TwoDeviceFirebaseTest::class.java.name))
            super.onStart()
            return
        }
        // adb reverse forwards these loopback ports to the host's Firebase Emulator Suite.
        FirebaseAuth.getInstance().useEmulator(HOST, AUTH_PORT)
        FirebaseFirestore.getInstance().apply {
            useEmulator(HOST, FIRESTORE_PORT)
            firestoreSettings = FirebaseFirestoreSettings.Builder(firestoreSettings)
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                .build()
        }
        super.onStart()
    }

    companion object {
        internal const val HOST = "127.0.0.1"
        internal const val AUTH_PORT = 9099
        private const val FIRESTORE_PORT = 8080
    }
}
