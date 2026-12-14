package org.mdchub.cardrivemate.feature.calls

import android.Manifest
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import org.mdchub.cardrivemate.feature.onboarding.PermissionChecker

object CallContactResolver {

    fun resolveCallerName(context: Context, rawPhoneNumber: String?): String {
        val number = rawPhoneNumber?.trim().orEmpty()
        if (number.isEmpty()) return "Unknown Caller"

        if (!PermissionChecker.hasPermission(context, Manifest.permission.READ_CONTACTS)) {
            return number
        }

        val lookupUri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        return runCatching {
            context.contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)?.trim()
                        if (!name.isNullOrEmpty()) return@runCatching name
                    }
                }
            }
            number
        }.getOrDefault(number)
    }
}
