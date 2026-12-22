package com.flykpicks.android.di

import com.flykpicks.android.image.BackPhotoBarcodeReader
import com.flykpicks.android.image.DiscPhotoEncoder
import com.flykpicks.android.image.ImageDecoderDiscPhotoEncoder
import com.flykpicks.android.image.MlKitBackPhotoBarcodeReader
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** The disc submission's photos (CLI-29, DEC-45). */
@Module
@InstallIn(SingletonComponent::class)
abstract class DiscPhotoModule {
    @Binds
    abstract fun bindDiscPhotoEncoder(impl: ImageDecoderDiscPhotoEncoder): DiscPhotoEncoder

    @Binds
    abstract fun bindBackPhotoBarcodeReader(impl: MlKitBackPhotoBarcodeReader): BackPhotoBarcodeReader
}
