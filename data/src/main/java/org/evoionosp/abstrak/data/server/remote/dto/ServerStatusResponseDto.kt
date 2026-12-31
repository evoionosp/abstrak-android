package org.evoionosp.abstrak.data.server.remote.dto
import com.google.gson.annotations.SerializedName

data class ServerStatusResponseDto(
    @SerializedName("app") val app: String? = null,
    @SerializedName("serverVersion") val serverVersion: String? = null,
    @SerializedName("language") val language: String? = null,
    @SerializedName("authFormData") val authFormData: AuthFormDataDto? = null,
)

data class AuthFormDataDto(
    @SerializedName("authLoginCustomMessage") val authLoginCustomMessage: String? = null,
)
