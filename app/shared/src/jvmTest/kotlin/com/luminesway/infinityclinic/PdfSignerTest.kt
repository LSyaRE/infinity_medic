package com.luminesway.infinityclinic

import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import org.bouncycastle.asn1.ASN1InputStream
import org.bouncycastle.asn1.cms.CMSAttributes
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.util.Date
import kotlin.test.*

// R-45: a PAdES-B-B signature that a validator (FirmaEC) accepts covers the whole file except its own /Contents.
class PdfSignerTest {

    @Test
    fun signatureIsValidAndCoversTheWholeDocument() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.genKeyPair()
        val name = X500Name("CN=Dra. Prueba,O=Infinity Clinic,C=EC")
        val now = System.currentTimeMillis()
        val cert = JcaX509CertificateConverter().getCertificate(
            JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date(now - 60_000), Date(now + 86_400_000), name, keys.public)
                .build(JcaContentSignerBuilder("SHA256withRSA").build(keys.private)),
        )
        val password = "secreto".toCharArray()
        val p12 = ByteArrayOutputStream().also {
            KeyStore.getInstance("PKCS12").apply {
                load(null, null)
                setKeyEntry("firma", keys.private, password, arrayOf(cert))
            }.store(it, password)
        }.toByteArray()
        val pdf = ByteArrayOutputStream().also { out -> PDDocument().use { it.addPage(PDPage()); it.save(out) } }.toByteArray()

        val signed = signPdf(pdf, p12, password)

        // Incremental: the original bytes are untouched.
        assertContentEquals(pdf, signed.copyOf(pdf.size))
        Loader.loadPDF(signed).use { doc ->
            val sig = doc.signatureDictionaries.single()
            assertEquals(PDSignature.SUBFILTER_ETSI_CADES_DETACHED.name, sig.subFilter)
            assertEquals("Dra. Prueba", sig.name)
            // ByteRange = [0, a, b, c]: from the start to the end of the file, with only the /Contents <hex> left out.
            val (start, before, after, rest) = sig.byteRange.toList()
            assertEquals(0, start)
            assertEquals(signed.size, after + rest)
            val gap = String(signed, before, after - before, Charsets.ISO_8859_1)
            assertTrue(gap.startsWith("<") && gap.endsWith(">") && gap.drop(1).dropLast(1).all { it.isLetterOrDigit() })

            // /Contents is padded with zeros up to its reserved size; BouncyCastle wants just the DER.
            val contents = ASN1InputStream(sig.getContents(signed)).readObject().encoded
            val cms = CMSSignedData(CMSProcessableByteArray(sig.getSignedContent(signed)), contents)
            val signer = cms.signerInfos.signers.single()
            assertTrue(signer.verify(JcaSimpleSignerInfoVerifierBuilder().build(cert)))
            assertNotNull(signer.signedAttributes[PKCSObjectIdentifiers.id_aa_signingCertificateV2])
            assertNull(signer.signedAttributes[CMSAttributes.signingTime])

            // Changing one signed byte breaks it.
            val tampered = sig.getSignedContent(signed).also { it[10] = (it[10] + 1).toByte() }
            assertFalse(runCatching { CMSSignedData(CMSProcessableByteArray(tampered), contents).signerInfos.signers.single().verify(JcaSimpleSignerInfoVerifierBuilder().build(cert)) }.getOrDefault(false))
        }
    }
}
