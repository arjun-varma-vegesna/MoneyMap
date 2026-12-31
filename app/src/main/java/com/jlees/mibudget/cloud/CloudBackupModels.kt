package com.jlees.mibudget.cloud

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class CloudProvider(val label: String) {
    @SerialName("google_drive") GOOGLE_DRIVE("Google Drive"),
    @SerialName("one_drive") ONE_DRIVE("OneDrive"),
}

data class CloudBackupFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val modifiedAt: String,
    val provider: CloudProvider,
)

const val CLOUD_BACKUP_FOLDER = "MoneyMap Backups"
