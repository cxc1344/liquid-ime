package io.liquidime.android.shader

/**
 * Day 5–6: Tunable optical presets for the AGSL Liquid Glass lens shader.
 */
data class OpticalProfile(
    val name: String,
    val squircleExp: Float,
    val bevelDp: Float,
    val refractionDp: Float,
    val dispersion: Float
) {
    companion object {
        val IOS26_CLEAR = OpticalProfile(
            name = "iOS 26 通透透镜",
            squircleExp = 4.2f,
            bevelDp = 22f,
            refractionDp = 26f,
            dispersion = 0.24f
        )

        val PRISMATIC_GLASS = OpticalProfile(
            name = "高色散棱镜",
            squircleExp = 4.0f,
            bevelDp = 26f,
            refractionDp = 32f,
            dispersion = 0.36f
        )

        val SMOKY_MINIMAL = OpticalProfile(
            name = "极简微折射",
            squircleExp = 4.6f,
            bevelDp = 16f,
            refractionDp = 18f,
            dispersion = 0.14f
        )

        val ALL = listOf(IOS26_CLEAR, PRISMATIC_GLASS, SMOKY_MINIMAL)
    }
}
