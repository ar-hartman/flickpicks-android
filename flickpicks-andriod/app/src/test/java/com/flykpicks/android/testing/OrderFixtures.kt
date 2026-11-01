package com.flykpicks.android.testing

// Orders and disputes in the shapes the backend sends (`OrderService`, `DisputeService`): enum
// values by their names (backend DEC-17), no item titles on orders the server created.

const val ORDERS_PATH = "v1/users/me/orders"
const val DISPUTES_PATH = "v1/users/me/disputes"
const val FILE_DISPUTE_PATH = "v1/disputes"

fun orderPath(id: String) = "$ORDERS_PATH/$id"
fun disputePath(id: String) = "v1/disputes/$id"

private fun String?.q() = this?.let { "\"$it\"" } ?: "null"

/** A page of the paginated envelope; the server's pages are 1-based and `totalPages` is 0 when empty. */
fun pageJson(vararg items: String, page: Int = 1, totalPages: Int = if (items.isEmpty()) 0 else 1) =
    """{"items":[${items.joinToString(",")}],"page":$page,"totalPages":$totalPages,"totalItems":${items.size}}"""

/** An order in the list (`OrderSummaryDTO`). */
fun orderJson(
    id: String,
    type: String = "SALE",
    status: String = "DELIVERED",
    title: String? = null,
    format: String? = "BLURAY",
    price: Double = 18.0,
) = """
{"id":"$id","type":"$type","status":"$status","itemTitle":${title.q()},"itemThumbnailUrl":null,
 "mediaFormat":${format.q()},"price":$price,"orderDate":"2026-10-01T18:00:00Z","trackingNumber":null}
"""

/** One order (`OrderDetailDTO`): a rental's dates and fee at the top level, a timeline step with no date yet. */
fun orderDetailJson(
    id: String,
    type: String = "RENTAL",
    status: String = "DELIVERED",
    title: String? = null,
    condition: String? = "LIKE_NEW",
    tracking: String? = null,
) = """
{"id":"$id","type":"$type","status":"$status","itemTitle":${title.q()},"itemThumbnailUrl":null,
 "mediaFormat":"FOUR_K_ULTRA_HD","price":12.0,"orderDate":"2026-10-01T18:00:00Z","trackingNumber":${tracking.q()},
 "condition":${condition.q()},"shippingCost":4.5,"tax":1.25,"fees":0.25,"sellerName":"dale","buyerName":"ada",
 "timeline":[{"id":"t1","label":"Ordered","date":"2026-10-01T18:00:00Z","completed":true},
             {"id":"t2","label":"Delivered","date":null,"completed":false}],
 "rentalStartDate":null,"rentalDueDate":null,"lateFeePerDay":1.5}
"""

/** A dispute in the list (`DisputeSummaryDTO`). */
fun disputeJson(
    id: String,
    orderId: String = "order-1234-5678",
    reason: String = "DAMAGED",
    status: String = "OPEN",
    resolution: String = "REPLACEMENT",
    description: String? = "The case arrived cracked.",
) = """
{"id":"$id","orderId":"$orderId","reason":"$reason","description":${description.q()},"status":"$status",
 "desiredResolution":"$resolution","createdAt":"2026-10-09T12:00:00Z","resolvedAt":null}
"""

/** One dispute (`DisputeDetailDTO`), also the answer to filing one. */
fun disputeDetailJson(
    id: String,
    orderId: String = "o1",
    reason: String = "DAMAGED",
    status: String = "OPEN",
    resolution: String = "REPLACEMENT",
    description: String? = "The case arrived cracked.",
    photos: String = "[]",
    messages: String = "[]",
    orderSummary: String? = """{"orderId":"$orderId","itemTitle":null,"itemThumbnailUrl":null,"price":42.0,"orderDate":"2026-10-01T18:00:00Z"}""",
) = """
{"id":"$id","orderId":"$orderId","reason":"$reason","description":${description.q()},"status":"$status",
 "desiredResolution":"$resolution","createdAt":"2026-10-09T12:00:00Z","resolvedAt":null,
 "photoUrls":$photos,"messages":$messages,"orderSummary":${orderSummary ?: "null"}}
"""
