package com.studyontv.parent

/**
 * 常见国内电视 / 盒子 / 投影仪开启无线 ADB（TCP 5555）的三步速查指南。
 */
object BrandGuides {
    data class Guide(
        val id: String,
        val brand: String,
        val steps: List<String>,
        val tip: String
    )

    val ALL: List<Guide> = listOf(
        Guide(
            id = "xiaomi",
            brand = "小米 / 红米",
            steps = listOf(
                "设置 → 关于 → 连按 7 次版本号",
                "账号与安全 → 开「未知来源」与「ADB 调试」"
            ),
            tip = ""
        ),
        Guide(
            id = "tcl",
            brand = "TCL / 雷鸟",
            steps = listOf(
                "设置 → 关于 → 连按版本号开开发者选项",
                "开发者选项 → 开「网络 ADB 调试」"
            ),
            tip = ""
        ),
        Guide(
            id = "hisense",
            brand = "海信 / Vidda",
            steps = listOf(
                "设置 → 关于本机 → 连按确认键",
                "开发者选项 → 开「ADB 调试」"
            ),
            tip = ""
        ),
        Guide(
            id = "skyworth",
            brand = "创维 / 酷开",
            steps = listOf(
                "设置 → 系统信息 → 连按 7 次确认键",
                "开启「ADB 调试」"
            ),
            tip = ""
        ),
        Guide(
            id = "sony",
            brand = "索尼",
            steps = listOf(
                "设置 → 关于 → 连按 7 次系统版本",
                "开发者选项 → 开「USB 调试」"
            ),
            tip = ""
        ),
        Guide(
            id = "box",
            brand = "盒子 / 投影",
            steps = listOf(
                "设置 → 关于 → 连按版本号",
                "开发者选项 → 开「ADB / 网络调试」"
            ),
            tip = ""
        ),
        Guide(
            id = "phone",
            brand = "手机 / 平板",
            steps = listOf(
                "开发者选项 → 开「无线调试」看 IP:端口",
                "下方填 IP:端口（5555 端口直接填 IP）"
            ),
            tip = ""
        )
    )
}
