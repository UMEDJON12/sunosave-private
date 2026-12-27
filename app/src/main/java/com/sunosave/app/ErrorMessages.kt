package com.sunosave.app

import androidx.annotation.StringRes

@StringRes
fun ErrorCode.messageRes(): Int = when (this) {
    ErrorCode.INVALID_LINK -> R.string.error_invalid_link
    ErrorCode.NETWORK -> R.string.error_network
    ErrorCode.LOGIN_REQUIRED -> R.string.error_login_required
    ErrorCode.TRACK_UNAVAILABLE -> R.string.error_track_unavailable
    ErrorCode.TRACK_NOT_READY -> R.string.error_track_not_ready
    ErrorCode.SUNO_CHANGED -> R.string.error_suno_changed
    ErrorCode.WEBVIEW_REQUIRED, ErrorCode.WEBVIEW -> R.string.error_webview
    ErrorCode.STORAGE -> R.string.error_storage
    ErrorCode.STORAGE_PERMISSION -> R.string.error_permission_storage
    ErrorCode.MEMORY -> R.string.error_memory
    ErrorCode.CANCELLED -> R.string.error_cancelled
    ErrorCode.CONVERSION -> R.string.error_conversion
    ErrorCode.DECRYPTION -> R.string.error_decryption
    ErrorCode.FILE_MISSING -> R.string.error_file_missing
    ErrorCode.DOWNLOAD_FAILED -> R.string.error_download_failed
    ErrorCode.UPDATE_CHECK -> R.string.error_update_check
    ErrorCode.UPDATE_DOWNLOAD -> R.string.error_update_download
    ErrorCode.UPDATE_VERIFY -> R.string.error_update_verify
    ErrorCode.UPDATE_PERMISSION -> R.string.error_update_permission
    ErrorCode.UPDATE_INSTALL -> R.string.error_update_install
    ErrorCode.UNKNOWN -> R.string.error_unknown
}
