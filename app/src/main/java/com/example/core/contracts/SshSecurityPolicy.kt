package com.example.core.contracts

enum class SshSecurityProfile {
    STRICT_PQ_MODERN,
    CNSA_2_0_PREFERRED,
    COMPATIBILITY_FALLBACK
}

data class SshAlgorithmSpec(
    val profile: SshSecurityProfile,
    val kexAlgorithms: List<String>,
    val ciphers: List<String>,
    val macs: List<String>,
    val hostKeyAlgorithms: List<String>,
    val pubkeyAcceptedAlgorithms: List<String>
)

object SshSecurityPolicy {
    private val strict = SshAlgorithmSpec(
        SshSecurityProfile.STRICT_PQ_MODERN,
        listOf("mlkem768x25519-sha256", "sntrup761x25519-sha512@openssh.com", "sntrup761x25519-sha512", "curve25519-sha256", "curve25519-sha256@libssh.org"),
        listOf("chacha20-poly1305@openssh.com", "aes256-gcm@openssh.com", "aes128-gcm@openssh.com"),
        listOf("hmac-sha2-512-etm@openssh.com", "hmac-sha2-256-etm@openssh.com"),
        listOf("ssh-ed25519-cert-v01@openssh.com", "ssh-ed25519", "rsa-sha2-512-cert-v01@openssh.com", "rsa-sha2-512"),
        listOf("ssh-ed25519-cert-v01@openssh.com", "ssh-ed25519", "rsa-sha2-512-cert-v01@openssh.com", "rsa-sha2-512")
    )
    private val cnsa = SshAlgorithmSpec(
        SshSecurityProfile.CNSA_2_0_PREFERRED,
        listOf("mlkem1024nistp384-sha384", "mlkem768x25519-sha256", "ecdh-sha2-nistp384", "curve25519-sha256"),
        listOf("aes256-gcm@openssh.com", "chacha20-poly1305@openssh.com"),
        strict.macs,
        listOf("ecdsa-sha2-nistp384-cert-v01@openssh.com", "ecdsa-sha2-nistp384", "ssh-ed25519-cert-v01@openssh.com", "ssh-ed25519", "rsa-sha2-512-cert-v01@openssh.com", "rsa-sha2-512"),
        listOf("ecdsa-sha2-nistp384-cert-v01@openssh.com", "ecdsa-sha2-nistp384", "ssh-ed25519-cert-v01@openssh.com", "ssh-ed25519", "rsa-sha2-512-cert-v01@openssh.com", "rsa-sha2-512")
    )
    private val fallback = strict.copy(
        profile = SshSecurityProfile.COMPATIBILITY_FALLBACK,
        kexAlgorithms = strict.kexAlgorithms + listOf("ecdh-sha2-nistp256", "ecdh-sha2-nistp384", "diffie-hellman-group14-sha256"),
        ciphers = strict.ciphers + listOf("aes256-ctr", "aes128-ctr"),
        hostKeyAlgorithms = strict.hostKeyAlgorithms + listOf("ecdsa-sha2-nistp256", "ecdsa-sha2-nistp384", "rsa-sha2-256"),
        pubkeyAcceptedAlgorithms = strict.pubkeyAcceptedAlgorithms + listOf("ecdsa-sha2-nistp256", "ecdsa-sha2-nistp384", "rsa-sha2-256")
    )

    fun specFor(profile: SshSecurityProfile): SshAlgorithmSpec = when (profile) {
        SshSecurityProfile.STRICT_PQ_MODERN -> strict
        SshSecurityProfile.CNSA_2_0_PREFERRED -> cnsa
        SshSecurityProfile.COMPATIBILITY_FALLBACK -> fallback
    }

    fun isPostQuantumKex(kex: String?): Boolean = kex?.startsWith("mlkem", ignoreCase = true) == true ||
        kex?.startsWith("sntrup", ignoreCase = true) == true
}
