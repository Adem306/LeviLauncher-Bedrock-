private fun loadMinecraftLibraries(
    gameManager: GamePackageManager,
    version: GameVersion,
    listener: ProgressListener,
    trace: LaunchTrace
) {
    listener.onProgress(46, "Loading native libraries")
    trace.mark("Minecraft library loading started")

    val initializeBundledSdk = gameManager.shouldLoadMallocRedirect()
    val hasTelemetryLibrary = gameManager.hasBundledTelemetryLibrary()
    val loadHttpClient = shouldLoadHttpClient(version)
    val useLibraryBundle = usesNativeLibraryBundle(version)

    if (loadHttpClient) {
        if (initializeBundledSdk) {
            trace.mark(
                "Native dependency reused",
                "libc++_shared.so linked with Minecraft"
            )
        } else {
            loadLibrary(gameManager, "c++_shared", 48, true, listener, trace)
        }

        loadLibrary(
            gameManager,
            "HttpClient.Android",
            52,
            true,
            listener,
            trace
        )
    }

    // Load dependencies before Minecraft to avoid libmaesdk.so not found.
    if (useLibraryBundle) {
        if (initializeBundledSdk || shouldLoadPlayFab(version)) {
            loadLibrary(
                gameManager,
                "PlayFabMultiplayer",
                53,
                true,
                listener,
                trace
            )
        }

        if (hasTelemetryLibrary) {
            loadLibrary(
                gameManager,
                "maesdk",
                54,
                true,
                listener,
                trace
            )
        }
    } else if (initializeBundledSdk) {
        loadLibrary(
            gameManager,
            "PlayFabMultiplayer",
            53,
            true,
            listener,
            trace
        )

        if (hasTelemetryLibrary) {
            loadLibrary(
                gameManager,
                "maesdk",
                54,
                true,
                listener,
                trace
            )
        }
    }

    if (useLibraryBundle) {
        val excludeLibs = HashSet<String>()
        val excludeReasons = HashMap<String, String>()

        if (loadHttpClient) {
            excludeLibs.add("c++_shared")
            excludeReasons["c++_shared"] =
                if (initializeBundledSdk) {
                    "linked with Minecraft dependency graph"
                } else {
                    "already loaded before the bundle"
                }

            excludeLibs.add("HttpClient.Android")
            excludeReasons["HttpClient.Android"] =
                "already loaded before the bundle"
        }

        if (initializeBundledSdk || shouldLoadPlayFab(version)) {
            excludeLibs.add("PlayFabMultiplayer")
            excludeReasons["PlayFabMultiplayer"] =
                "loaded before Minecraft"
        } else {
            excludeLibs.add("PlayFabMultiplayer")
            excludeReasons["PlayFabMultiplayer"] =
                "not required by this Minecraft version"
        }

        if (hasTelemetryLibrary) {
            excludeLibs.add("maesdk")
            excludeReasons["maesdk"] =
                "loaded before Minecraft"
        } else {
            excludeLibs.add("maesdk")
            excludeReasons["maesdk"] =
                "not used by this Minecraft version"
        }

        // Skip gxcore bootstrap in this library-loading path.
        excludeLibs.add("gxcore")
        excludeReasons["gxcore"] =
            "gxcore bootstrap disabled for compatibility"

        listener.onProgress(56, "Loading native libraries")
        trace.mark(
            "Minecraft native library bundle loading started",
            "1.21.110+ layout"
        )

        val failedLibraries = gameManager
            .loadAllLibraries(
                excludeLibs,
                trace,
                listener,
                56,
                74,
                excludeReasons
            )
            .filterNot { it.loaded }

        if (failedLibraries.isNotEmpty()) {
            val details = failedLibraries.joinToString(
                separator = "\n"
            ) { result ->
                "${result.fileName}: ${result.detail ?: "unknown error"}"
            }

            trace.error("Native library bundle load failed", details)

            throw RuntimeException(
                "Failed to load native libraries:\n$details"
            )
        }

        trace.mark("Minecraft native library bundle loading finished")

    } else {
        if (!loadHttpClient) {
            loadLibrary(
                gameManager,
                "c++_shared",
                50,
                true,
                listener,
                trace
            )
        }

        loadLibrary(
            gameManager,
            "fmod",
            56,
            true,
            listener,
            trace
        )

        loadLibrary(
            gameManager,
            "MediaDecoders_Android",
            62,
            true,
            listener,
            trace
        )

        if (gameManager.shouldLoadMallocRedirect()) {
            loadLibrary(
                gameManager,
                "MallocRedirect",
                66,
                true,
                listener,
                trace
            )
        }

        loadLibrary(
            gameManager,
            "minecraftpe",
            70,
            true,
            listener,
            trace
        )

        loadLibrary(
            gameManager,
            "gxcore",
            74,
            true,
            listener,
            trace
        )
    }

    trace.mark("Minecraft library loading finished")
}
