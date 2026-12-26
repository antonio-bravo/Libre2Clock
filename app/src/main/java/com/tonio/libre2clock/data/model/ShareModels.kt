package com.tonio.libre2clock.data.model

import androidx.annotation.Keep
import com.google.firebase.firestore.PropertyName
import kotlinx.serialization.Serializable

enum class AppRole {
    PATIENT,
    FOLLOWER
}

@Keep
@Serializable
data class ShareInvite(
    @PropertyName("code") val code: String = "",
    @PropertyName("ownerUid") val ownerUid: String = "",
    @PropertyName("patientId") val patientId: String = "",
    @PropertyName("label") val label: String = "",
    @PropertyName("createdAtMs") val createdAtMs: Long = System.currentTimeMillis(),
    @PropertyName("expiresAtMs") val expiresAtMs: Long? = null,
    @get:PropertyName("isUsed") @set:PropertyName("isUsed") var isUsed: Boolean = false,
    @get:PropertyName("active") @set:PropertyName("active") var active: Boolean = true,
    @get:PropertyName("multiUse") @set:PropertyName("multiUse") var multiUse: Boolean = false,
    // UIDs de los seguidores que ya han canjeado el código (lo exige firestore.rules)
    @PropertyName("usedBy") val usedBy: List<String> = emptyList()
)

@Keep
@Serializable
data class FollowerInfo(
    @PropertyName("followerUid") val followerUid: String = "",
    @PropertyName("label") val label: String = "",
    @get:PropertyName("active") @set:PropertyName("active") var active: Boolean = true,
    @PropertyName("createdAtMs") val createdAtMs: Long = System.currentTimeMillis(),
    @PropertyName("expiresAtMs") val expiresAtMs: Long? = null,
    // Código de invitación con el que se dio de alta (permite revocar al borrar el código)
    @PropertyName("inviteCode") val inviteCode: String = ""
)

@Keep
@Serializable
data class FollowedPatient(
    val patientUid: String = "",
    val patientId: String = "",
    val label: String = "",
    val addedAtMs: Long = System.currentTimeMillis()
)
