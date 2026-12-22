package tech.opena.giflens

internal object SecretVault {
    private val mA = intArrayOf(90, 195, 25, 142, 71, 178, 109, 241)
    private val mB = intArrayOf(60, 145, 229, 42, 116, 216, 15, 99)

    private val pA = intArrayOf(4, 162, 118, 157, 70, 254, 186, 41, 203, 48, 164, 18, 230, 118, 19, 221, 56, 194, 125, 142, 1, 70, 180, 26, 165, 110, 145, 33, 247, 147, 64, 181, 86, 248, 64, 203, 241, 104, 174, 117, 231, 105, 150, 35, 10, 244, 18, 186, 39, 155, 27, 78, 179)
    private val pB = intArrayOf(61, 156, 199, 102, 173, 36, 145, 147, 180, 66, 100, 90, 59, 198, 94, 122, 35, 158, 230, 203, 191, 3, 251, 219, 147, 6, 135, 78, 59, 218, 60, 92)

    fun geminiKey(): String = unpack(pA, mA, 31)

    fun giphyKey(): String = unpack(pB, mB, 73)

    private fun unpack(payload: IntArray, mask: IntArray, salt: Int): String {
        val bytes = ByteArray(payload.size)
        for (i in payload.indices) {
            val k = (mask[i % mask.size] xor ((i * 17 + salt) and 0xFF)) and 0xFF
            bytes[i] = (payload[i] xor k).toByte()
        }
        return String(bytes, Charsets.UTF_8)
    }
}
