package ru.dndshare.data

private const val origin="https://dndshare.ru"
private const val bucket="https://storage.yandexcloud.net/dndshare/"
private val storageId=Regex("/api/storage/images/[1-9][0-9]{0,18}")
private val videoId=Regex("/api/storage/videos/[1-9][0-9]{0,18}")

internal fun ownedImagePath(address:String)=address.matches(storageId)

internal fun bucketAsset(address:String):Boolean {
    if (!address.startsWith(bucket) || address.length !in (bucket.length+1)..4096) return false
    if (".." in address || '#' in address || address.any { it.isWhitespace() || it.isISOControl() || it=='\\' }) return false
    return listOf("%2e","%2f","%5c").none { address.substringBefore('?').contains(it,ignoreCase=true) }
}

/** Printers use the account's existing image transport. The local form
 * keeps a browser preview on its own origin, including isolated QA builds. */
fun printImageAddress(url:String):String? {
    val relative=url.removePrefix(origin)
    return when {
        ownedImagePath(relative) -> relative
        bucketAsset(url) -> url
        else -> null
    }
}

/** Public presentation videos require a complete HTTPS URL. */
fun presentationAsset(address:String):String? {
    if (bucketAsset(address)) return address
    if (!address.startsWith(origin)) return null
    val relative=address.removePrefix(origin)
    return address.takeIf { ownedImagePath(relative) || relative.matches(videoId) }
}
