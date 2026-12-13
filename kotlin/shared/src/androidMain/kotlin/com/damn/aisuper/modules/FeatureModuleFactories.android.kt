package com.damn.aisuper.modules

import com.damn.aisuper.modules.impl.geolocation.android.AndroidGeolocationFeatureModuleFactory

actual fun platformFeatureModuleFactories(): List<FeatureModuleFactory> = listOfNotNull(
    AndroidGeolocationFeatureModuleFactory,
    loadOptionalFactory("com.damn.aisuper.modules.impl.samsunghealth.android.AndroidSamsungHealthFeatureModuleFactory")
)

private fun loadOptionalFactory(className: String): FeatureModuleFactory? = runCatching {
    val clazz = Class.forName(className)
    clazz.getField("INSTANCE").get(null) as? FeatureModuleFactory
}.getOrNull()
