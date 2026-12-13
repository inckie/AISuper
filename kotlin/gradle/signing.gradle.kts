import java.util.Properties

val loadSigningConfig: () -> Map<String, String>? = {
    val propFile = project.rootProject.file("local.properties")
    if (propFile.canRead()) {
        val properties = Properties()
        propFile.inputStream().use { properties.load(it) }
        val keystorePath = properties.getProperty("keystore_path")?.trim()
        val keystorePassword = properties.getProperty("keystore_password")
        val keyAlias = properties.getProperty("key_alias")?.trim()
        val keyPassword = properties.getProperty("key_password")

        if (!keystorePath.isNullOrEmpty() &&
            !keystorePassword.isNullOrEmpty() &&
            !keyAlias.isNullOrEmpty() &&
            !keyPassword.isNullOrEmpty()
        ) {
            mapOf(
                "keystore_path" to keystorePath,
                "keystore_password" to keystorePassword,
                "key_alias" to keyAlias,
                "key_password" to keyPassword
            )
        } else {
            null
        }
    } else {
        null
    }
}

project.extra["signingConfigMap"] = loadSigningConfig()
