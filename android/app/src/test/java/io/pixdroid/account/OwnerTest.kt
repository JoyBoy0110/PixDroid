package io.pixdroid.account

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

// The owner's own address stays out of the public repository, so only the refusals are tested.
class OwnerTest {
    @Test
    fun othersAreNotTheOwner() {
        assertFalse(isOwner(null))
        assertFalse(isOwner(""))
        assertFalse(isOwner("someone@gmail.com"))
    }
}
