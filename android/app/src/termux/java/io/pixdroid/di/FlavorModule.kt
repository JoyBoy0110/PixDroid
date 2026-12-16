package io.pixdroid.di

import io.pixdroid.backend.api.BackendLifecycle
import io.pixdroid.backend.api.NoopBackendLifecycle
import org.koin.dsl.module

val flavorModule = module {
    single<BackendLifecycle> { NoopBackendLifecycle() }
}
