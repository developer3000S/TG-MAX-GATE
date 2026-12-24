package com.example.data.network

import com.example.domain.GatewayLogic
import java.io.IOException
import okhttp3.Interceptor
import okhttp3.Response

class EgressBlockedException(val host: String, message: String) : IOException(message)

/**
 * Enforces Rev 3.0 §3.3 deny-by-default egress policy inside OkHttp.
 * Blocks known mobile telemetry/analytics hosts and any non-allowlisted host.
 */
class EgressGuardInterceptor(
    private val allowedHostsProvider: () -> Set<String>,
    private val blockedPatternsProvider: () -> Set<String>,
    private val onHostBlocked: (String) -> Unit
) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val host = chain.request().url.host.lowercase()
        val blockedPatterns = blockedPatternsProvider()
        val allowedHosts = allowedHostsProvider()

        if (blockedPatterns.any { GatewayLogic.matchesDomainPattern(host, it) }) {
            onHostBlocked(host)
            throw EgressBlockedException(
                host = host,
                message = "Egress-контроль заблокировал запрещённый хост: $host"
            )
        }

        val isAllowed = allowedHosts.any { GatewayLogic.matchesDomainPattern(host, it) }
        if (!isAllowed) {
            onHostBlocked(host)
            throw EgressBlockedException(
                host = host,
                message = "Egress-контроль (deny-by-default): хост $host отсутствует в allowlist"
            )
        }

        return chain.proceed(chain.request())
    }
}
