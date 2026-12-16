package com.tunebridge.app

import android.app.Application
import com.tunebridge.app.data.apple.AppleMusicApiClient
import com.tunebridge.app.data.local.CredentialStore
import com.tunebridge.app.data.local.MigrationDatabase
import com.tunebridge.app.data.qq.QqMusicClient
import com.tunebridge.app.domain.matching.TrackMatcher

class TuneBridgeApplication : Application() {

    val credentialStore: CredentialStore by lazy { CredentialStore(this) }
    val database: MigrationDatabase by lazy { MigrationDatabase.getInstance(this) }
    val qqMusicClient: QqMusicClient by lazy { QqMusicClient() }
    val appleMusicApiClient: AppleMusicApiClient by lazy { AppleMusicApiClient() }
    val trackMatcher: TrackMatcher by lazy { TrackMatcher() }
}
