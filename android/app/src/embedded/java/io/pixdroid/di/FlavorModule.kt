package io.pixdroid.di

import io.pixdroid.backend.api.BackendLifecycle
import io.pixdroid.backend.loader.EmbeddedBackendLifecycle
import io.pixdroid.backend.loader.GatewayProcessManager
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val flavorModule = module {
    single { GatewayProcessManager(androidContext(), get()) }
    single<BackendLifecycle> { EmbeddedBackendLifecycle(androidContext(), get()) }
}
