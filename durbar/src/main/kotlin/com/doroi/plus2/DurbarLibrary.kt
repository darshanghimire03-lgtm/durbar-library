package com.doroi.plus2

import android.app.Application
import com.doroi.plus2.core.firebase.FcmTopicManager
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.repository.BadgeRepository
import com.doroi.plus2.feature.account.ContinueAsManager
import com.doroi.plus2.notifications.PostNotificationHelper

/** Call [init] once from the host app's Application.onCreate(). */
object DurbarLibrary {
    fun init(app: Application) {
        if (FirebaseUtils.isOfflineSyncEnabled(app)) {
            FirebaseUtils.applyOfflineSync(true)
        }
        BadgeRepository.init(app)
        ContinueAsManager.attach(app)
        PostNotificationHelper.createChannels(app)
        FcmTopicManager.attach(app)
    }
}
