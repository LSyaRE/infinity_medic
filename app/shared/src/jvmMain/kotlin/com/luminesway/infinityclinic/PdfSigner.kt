package com.luminesway.infinityclinic

import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions
import org.bouncycastle.asn1.DERSet
import org.bouncycastle.asn1.cms.Attribute
import org.bouncycastle.asn1.cms.AttributeTable
import org.bouncycastle.asn1.cms.CMSAttributes
import org.bouncycastle.asn1.ess.ESSCertIDv2
import org.bouncycastle.asn1.ess.SigningCertificateV2
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.DefaultSignedAttributeTableGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Calendar
import javax.naming.ldap.LdapName

/**
 * Signs [pdf] with the person's certificate as PAdES-B-B (R-45): an incremental update, so the bytes the server made
 * stay as they were and the signature covers all of them. [p12] and [password] are only used here, in memory: they
 * never reach the server and are never saved.
 *
 * Throws if the file isn't a PKCS#12 keystore, the password is wrong, or it holds no private key.
 */
internal fun signPdf(pdf: ByteArray, p12: ByteArray, password: CharArray): ByteArray {
    val store = KeyStore.getInstance("PKCS12").apply { load(p12.inputStream(), password) }
    val alias = store.aliases().toList().first { store.isKeyEntry(it) }
    val key = store.getKey(alias, password) as PrivateKey
    val chain = store.getCertificateChain(alias).map { it as X509Certificate }
    val cert = chain.first()

    val signature = PDSignature().apply {
        setFilter(PDSignature.FILTER_ADOBE_PPKLITE)
        setSubFilter(PDSignature.SUBFILTER_ETSI_CADES_DETACHED)
        name = LdapName(cert.subjectX500Principal.name).rdns.lastOrNull { it.type.equals("CN", true) }?.value?.toString()
        signDate = Calendar.getInstance() // PAdES: the time goes here, not as a signing-time attribute
    }
    return Loader.loadPDF(pdf).use { doc ->
        SignatureOptions().use { options ->
            options.preferredSignatureSize = 32 * 1024 // room for a CA chain
            doc.addSignature(signature, { content -> cades(content.readAllBytes(), key, chain) }, options)
            ByteArrayOutputStream().also { doc.saveIncremental(it) }.toByteArray()
        }
    }
}

/** The detached CMS of PAdES-B-B: signing-certificate-v2 is required, signing-time is not allowed (ETSI EN 319 142-1). */
private fun cades(content: ByteArray, key: PrivateKey, chain: List<X509Certificate>): ByteArray {
    val cert = chain.first()
    val signingCertificate = Attribute(
        PKCSObjectIdentifiers.id_aa_signingCertificateV2,
        DERSet(SigningCertificateV2(ESSCertIDv2(MessageDigest.getInstance("SHA-256").digest(cert.encoded)))),
    )
    val attributes = object : DefaultSignedAttributeTableGenerator(AttributeTable(DERSet(signingCertificate))) {
        override fun getAttributes(parameters: MutableMap<Any?, Any?>?): AttributeTable =
            super.getAttributes(parameters).remove(CMSAttributes.signingTime)
    }
    val algorithm = if (key.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA"
    val signer = JcaSignerInfoGeneratorBuilder(JcaDigestCalculatorProviderBuilder().build())
        .setSignedAttributeGenerator(attributes)
        .build(JcaContentSignerBuilder(algorithm).build(key), cert)
    return CMSSignedDataGenerator().apply {
        addSignerInfoGenerator(signer)
        addCertificates(JcaCertStore(chain))
    }.generate(CMSProcessableByteArray(content), false).encoded
}
