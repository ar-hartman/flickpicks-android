package com.flykpicks.android.store

import com.flykpicks.android.di.ApplicationScope
import com.flykpicks.android.model.enums.DisputeReason
import com.flykpicks.android.model.enums.ResolutionType
import com.flykpicks.android.model.profile.DisputeDetailDTO
import com.flykpicks.android.service.DisputeService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Files disputes, and counts them so a dispute list on the back stack knows to reload.
 *
 * A filing runs in the application scope, so leaving File a Dispute mid-request can't cut it
 * short: the server doesn't yet refuse a second dispute on an order, so a filing that went through
 * unseen and was then tried again would file twice.
 */
@Singleton
class DisputeFilings @Inject constructor(
    private val service: DisputeService,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val _count = MutableStateFlow(0)

    /** Disputes filed since launch. */
    val count: StateFlow<Int> = _count.asStateFlow()

    /** Throws what the server refused. */
    suspend fun file(
        orderId: String,
        reason: DisputeReason,
        description: String,
        resolution: ResolutionType,
    ): DisputeDetailDTO = scope.async {
        service.fileDispute(orderId, reason, description, resolution).also { _count.update { it + 1 } }
    }.await()
}
