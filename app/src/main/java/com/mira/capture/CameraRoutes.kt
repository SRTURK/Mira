package com.mira.capture

// Camera2 lists openable devices separately from the sensors behind logical cameras.
// Prefer a direct route when a physical camera is also public.
internal fun cameraRoutes(public: Map<String, Set<String>>): Map<String, String> {
    val routes = public.keys.associateWith { it }.toMutableMap()
    for ((openId, sensors) in public) {
        for (id in sensors) routes.putIfAbsent(id, openId)
    }
    return routes
}
