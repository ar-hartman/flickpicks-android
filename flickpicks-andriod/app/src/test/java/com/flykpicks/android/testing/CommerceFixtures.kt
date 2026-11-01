package com.flykpicks.android.testing

const val ADDRESSES_PATH = "v1/users/me/addresses"
const val PAYMENT_METHODS_PATH = "v1/users/me/payment-methods"
const val SETUP_INTENT_PATH = "v1/users/me/payment-methods/setup-intent"
const val MEMBERSHIP_CHANGE_PATH = "v1/users/me/membership/change"
const val MEMBERSHIP_CANCEL_PATH = "v1/users/me/membership/cancel"

fun addressPath(id: String) = "$ADDRESSES_PATH/$id"

/** An address as the server sends it (`AddressDTO`, with `default`). */
fun addressJson(id: String, line1: String = "1 Main St", isDefault: Boolean = false) = """
{"id":"$id","fullName":"Ada Lovelace","line1":"$line1","line2":null,"city":"Springfield","state":"IL",
 "postalCode":"62701","country":"US","default":$isDefault}
"""

fun cardPath(id: String) = "$PAYMENT_METHODS_PATH/$id"

/** A card as the server sends it (`PaymentMethodDTO`). */
fun cardJson(id: String, last4: String = "4242", isDefault: Boolean = false) =
    """{"id":"$id","brand":"visa","last4":"$last4","expiryMonth":4,"expiryYear":2028,"default":$isDefault}"""

/** A membership as the server sends it: tiers lowercase, the renewal a bare date. */
fun planJson(tier: String, canceled: Boolean = false, renewal: String? = "2026-11-15") =
    """{"tier":"$tier","price":9.99,"renewalDate":${renewal?.let { "\"$it\"" } ?: "null"},"canceled":$canceled}"""
