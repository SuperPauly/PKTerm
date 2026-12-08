package com.example.data.ssh

import com.example.core.contracts.SshAlgorithmSpec
import com.example.core.contracts.SshSecurityPolicy
import com.example.core.contracts.SshSecurityProfile
import java.util.Properties

object JschSecurityConfigurator {
    fun properties(profile: SshSecurityProfile): Properties = properties(SshSecurityPolicy.specFor(profile))

    fun properties(spec: SshAlgorithmSpec): Properties = Properties().apply {
        setProperty("kex", spec.kexAlgorithms.joinToString(","))
        setProperty("cipher.c2s", spec.ciphers.joinToString(","))
        setProperty("cipher.s2c", spec.ciphers.joinToString(","))
        setProperty("mac.c2s", spec.macs.joinToString(","))
        setProperty("mac.s2c", spec.macs.joinToString(","))
        setProperty("server_host_key", spec.hostKeyAlgorithms.joinToString(","))
        setProperty("PubkeyAcceptedAlgorithms", spec.pubkeyAcceptedAlgorithms.joinToString(","))
        setProperty("enable_server_sig_algs", "yes")
        setProperty("compression.s2c", "none")
        setProperty("compression.c2s", "none")
        setProperty("CheckKexes", spec.kexAlgorithms.joinToString(","))
        setProperty("CheckCiphers", spec.ciphers.joinToString(","))
        setProperty("CheckMacs", spec.macs.joinToString(","))
        setProperty("CheckSignatures", spec.hostKeyAlgorithms.joinToString(","))
        // Pin Bouncy Castle lightweight implementations so Android API 24-32 devices
        // (whose JCE lacks X25519/Ed25519/ML-KEM) never hit NoSuchAlgorithmException.
        // JSch only selects its jce.* variants when JavaVersion >= 15/24, which never
        // holds on Android, but binding explicitly keeps us independent of that probe.
        setProperty("mlkem768", "com.jcraft.jsch.bc.MLKEM768")
        setProperty("mlkem1024", "com.jcraft.jsch.bc.MLKEM1024")
        setProperty("sntrup761", "com.jcraft.jsch.bc.SNTRUP761")
        setProperty("xdh", "com.jcraft.jsch.bc.XDH")
        setProperty("keypairgen.eddsa", "com.jcraft.jsch.bc.KeyPairGenEdDSA")
        setProperty("ssh-ed25519", "com.jcraft.jsch.bc.SignatureEd25519")
    }

    fun formatFailure(profile: SshSecurityProfile, banner: String?, failure: Throwable): String {
        val safeBanner = banner.orEmpty().takeIf { it.matches(Regex("SSH-2\\.[0-9]+-[A-Za-z0-9._-]{1,64}")) }.orEmpty()
        return "SSH handshake failed: profile=$profile, server=$safeBanner, failure=${failure.javaClass.simpleName}"
    }
}
