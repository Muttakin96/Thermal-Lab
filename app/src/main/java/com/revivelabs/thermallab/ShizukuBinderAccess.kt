package com.revivelabs.thermallab

import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper

internal object ShizukuBinderAccess {
    fun asInterface(serviceName: String, interfaceName: String): Any {
        val binder = SystemServiceHelper.getSystemService(serviceName)
            ?: throw IllegalStateException("$serviceName service is unavailable")
        val stub = Class.forName("$interfaceName\$Stub")
        return HiddenApiBypass.invoke(stub, null, "asInterface", ShizukuBinderWrapper(binder))
            ?: throw IllegalStateException("$interfaceName interface is unavailable")
    }

    fun invoke(service: Any, method: String, vararg args: Any?): Any? =
        HiddenApiBypass.invoke(service.javaClass, service, method, *args)
}
