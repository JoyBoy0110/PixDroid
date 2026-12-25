package io.pixdroid.account

import java.security.MessageDigest

/** SHA-256 of the owner's Google address: the repository is public, so the address is not written here. */
private const val OWNER = "2a06627e1e90c1b972771d4c505bc970b17f8bedced39d7e898b6091de5e03e5"

fun isOwner(email: String?): Boolean = email != null &&
    MessageDigest.getInstance("SHA-256").digest(email.trim().lowercase().toByteArray())
        .joinToString("") { "%02x".format(it) } == OWNER
