package app.vsmobile.dict

import java.io.IOException

class FakeHttp(private val handler: (String) -> HttpResponse) : HttpGet {
    val urls = mutableListOf<String>()
    override suspend fun get(url: String, timeoutMs: Int): HttpResponse {
        urls += url
        return handler(url)
    }

    companion object {
        fun failing() = FakeHttp { throw IOException("Connection refused") }
    }
}
