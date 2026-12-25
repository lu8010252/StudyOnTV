package com.studyontv.parent

import java.util.Locale

/**
 * 常见国内电视 / 盒子 / 投影仪开启无线 ADB（TCP 5555）的速查指南，支持经 `:parent-runtime` 热更扩展。
 */
object BrandGuides {
    data class Guide(
        val id: String,
        val brand: String,
        val steps: List<String>
    )

    val ALL: List<Guide>
        get() = ParentRuntimeManager.withFallback { rt ->
            rt.brandGuides(Locale.getDefault().toLanguageTag()).map { Guide(it.id, it.brand, it.steps) }
        }
}
