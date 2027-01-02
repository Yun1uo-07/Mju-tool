package com.mju.campus.data

/** 绩点公式模型已下沉至纯 Kotlin 模块 `:sdk:jwgl`。 */
typealias GpaBand = com.mju.sdk.jwgl.GpaBand
typealias GpaFormula = com.mju.sdk.jwgl.GpaFormula

val GpaFormula.name: String
    get() = this.displayName
