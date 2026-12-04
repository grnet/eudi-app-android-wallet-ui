/*
 * Copyright (c) 2026 European Commission
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be approved by the European
 * Commission - subsequent versions of the EUPL (the "Licence"); You may not use this work
 * except in compliance with the Licence.
 *
 * You may obtain a copy of the Licence at:
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software distributed under
 * the Licence is distributed on an "AS IS" basis, WITHOUT WARRANTIES OR CONDITIONS OF
 * ANY KIND, either express or implied. See the Licence for the specific language
 * governing permissions and limitations under the Licence.
 */

package eu.europa.ec.corelogic.config

import android.content.Context
import eu.europa.ec.corelogic.BuildConfig
import eu.europa.ec.corelogic.extension.getX509CertificateFromRaw
import eu.europa.ec.corelogic.extension.setEnforcement
import eu.europa.ec.corelogic.model.DocumentIdentifier
import eu.europa.ec.corelogic.provider.RegistrationCheckProvider
import eu.europa.ec.corelogic.transactiondata.ScaPaymentTransactionType
import eu.europa.ec.eudi.etsi119602.datamodel.Uri
import eu.europa.ec.eudi.etsi1196x2.consultation.AttestationClassifications
import eu.europa.ec.eudi.etsi1196x2.consultation.AttestationIdentifier
import eu.europa.ec.eudi.etsi1196x2.consultation.AttestationIdentifierPredicate
import eu.europa.ec.eudi.etsi1196x2.consultation.SupportedLists
import eu.europa.ec.eudi.etsi1196x2.consultation.VerificationContext
import eu.europa.ec.eudi.openid4vci.CredentialReusePolicies
import eu.europa.ec.eudi.openid4vci.EudiReusePolicyType
import eu.europa.ec.eudi.wallet.EudiWalletConfig
import eu.europa.ec.eudi.wallet.dcapi.DCAPIProtocol
import eu.europa.ec.eudi.wallet.document.CreateDocumentSettings.CredentialPolicy
import eu.europa.ec.eudi.wallet.document.KeyProtectionPolicy
import eu.europa.ec.eudi.wallet.issue.openid4vci.OpenId4VciManager
import eu.europa.ec.eudi.wallet.issue.openid4vci.dpop.DPopConfig
import eu.europa.ec.eudi.wallet.logging.Logger
import eu.europa.ec.eudi.wallet.registration.issuer.IssuerRegistrationPolicy
import eu.europa.ec.eudi.wallet.registration.relyingparty.WrpRegistrationPolicy
import eu.europa.ec.eudi.wallet.transfer.openId4vp.ClientIdScheme
import eu.europa.ec.eudi.wallet.transfer.openId4vp.Format
import eu.europa.ec.eudi.wallet.transfer.openId4vp.TransactionDataType
import eu.europa.ec.eudi.wallet.trust.PkixRevocationPolicy
import eu.europa.ec.eudi.wallet.trust.TrustPolicy
import eu.europa.ec.resourceslogic.R
import eu.europa.ec.resourceslogic.provider.ResourceProvider
import io.ktor.client.HttpClient
import java.security.cert.X509Certificate
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

internal class WalletCoreConfigImpl(
    private val registrationCheckProvider: RegistrationCheckProvider,
    private val resourceProvider: ResourceProvider,
) : WalletCoreConfig, KoinComponent {

    private var _config: EudiWalletConfig? = null

    // GRNET fork: the PID's name in Android's selector, as the wallet names the group of PIDs.
    private val pidTitle: String
        get() = get<Context>().getString(R.string.documents_screen_pid_group_title)

    // GRNET fork: shared by configureEtsiTrust and GrnetTrust, which rebuilds the same
    // pipeline to add GRNET's anchors.
    // Which lists, from the trustLists and emptyTrustLists build arguments (see
    // AndroidLibraryConventionPlugin): upstream's by default, or the Commission's
    // for the Launchpad testbed, where any of pid, wrpac and wrprc can be swapped
    // for its empty twin for the negative cases.
    private val loteLocations = when (BuildConfig.TRUST_LISTS) {
        "ec" -> {
            val empty = BuildConfig.EMPTY_TRUST_LISTS.split(",").map { it.trim() }
            fun ec(name: String) = Uri(
                "https://development.trust.tech.ec.europa.eu/lists/eudiw/" +
                        if (name.substringBefore('-') in empty) "${name}_empty.json" else "$name.json"
            )
            SupportedLists(
                pidProviders = ec("pid-providers"),
                wrpacProviders = ec("wrpac-providers"),
                wrprcProviders = ec("wrprc-providers"),
            )
        }

        else -> SupportedLists(
            pidProviders = Uri("https://trustedlist.serviceproviders.eudiw.dev/LOTE/json/PIDProviders.jwt"),
            wrpacProviders = Uri("https://trustedlist.serviceproviders.eudiw.dev/LOTE/json/WRPACProviders.jwt"),
            wrprcProviders = Uri("https://trustedlist.serviceproviders.eudiw.dev/LOTE/json/WRPRCProviders.jwt"),
            pubEaaProviders = Uri("https://trustedlist.serviceproviders.eudiw.dev/LOTE/json/PubEAAProviders.jwt"),
        )
    }

    private val classifications = AttestationClassifications(
        pids = AttestationIdentifierPredicate.any(
            identifiers = setOf(
                AttestationIdentifier.MDoc(
                    docType = DocumentIdentifier.MdocPid.formatType
                ),
                AttestationIdentifier.SDJwtVc(
                    vct = DocumentIdentifier.SdJwtPid.formatType
                ),
            )
        )
    )

    // GRNET fork: what the trusted lists themselves must be signed under, which wallet-core
    // checks since 0.32 and GrnetTrust checks the same way. Upstream's lists are signed under its
    // PID Issuer CA 02, the Commission's under CommisSign - 2, under the Commission's Root CA - 2.
    private val loteSignerAnchors: List<X509Certificate> by lazy {
        when (BuildConfig.TRUST_LISTS) {
            "ec" -> listOf(R.raw.ec_commissign_2, R.raw.ec_root_ca_2)
            else -> listOf(R.raw.pidissuerca02_eu)
        }.map { resourceProvider.getX509CertificateFromRaw(it) }
    }

    // From Koin rather than the constructor, which the demo flavour's
    // WalletCoreConfigImpl shares through provideWalletCoreConfig.
    private val grnetTrust by lazy {
        GrnetTrust(
            context = get<Context>(),
            httpClient = get<HttpClient>(),
            loteLocations = loteLocations,
            loteSignerAnchors = loteSignerAnchors,
            withGrnetAnchors = BuildConfig.GRNET_TRUST_ANCHORS,
        )
    }

    override val isRegistrationCheckEnabled: Boolean by lazy {
        runBlocking { registrationCheckProvider.isEnabled() }
    }

    override val readerAuthenticationEnforcement: ReaderAuthenticationEnforcement
        get() = ReaderAuthenticationEnforcement.ENFORCE_IF_PRESENT

    override val config: EudiWalletConfig
        get() {
            if (_config == null) {
                _config = EudiWalletConfig {
                    configureLogging(
                        level = if (BuildConfig.DEBUG) Logger.LEVEL_DEBUG else Logger.LEVEL_INFO
                    )
                    configureDocumentKeyCreation(
                        userAuthentication = KeyProtectionPolicy.Disabled,
                        strongBox = KeyProtectionPolicy.IfSupported,
                        userAuthenticationTimeout = 30.seconds
                    )
                    configureOpenId4Vp {
                        withClientIdSchemes(
                            listOf(
                                ClientIdScheme.X509SanDns,
                                ClientIdScheme.X509Hash
                            )
                        )
                        withSchemes(
                            listOf(
                                BuildConfig.OPENID4VP_SCHEME,
                                BuildConfig.EUDI_OPENID4VP_SCHEME,
                                BuildConfig.MDOC_OPENID4VP_SCHEME,
                                BuildConfig.HAIP_OPENID4VP_SCHEME,
                                BuildConfig.EAAP_OPENID4VP_SCHEME
                            )
                        )
                        withFormats(
                            Format.MsoMdoc.ES256, Format.SdJwtVc.ES256
                        )
                        withTransactionDataTypes(
                            TransactionDataType.QES_APPROVAL,
                            TransactionDataType.QES,
                            // GRNET fork: TS12 card payments, for the WE BUILD PA2 demo. Also
                            // used to read them back from the transaction log.
                            TransactionDataType(ScaPaymentTransactionType)
                        )
                    }

                    configureDCAPI {
                        withEnabled(true)
                        withSupportedProtocols(
                            DCAPIProtocol.ISO_MDOC,
                            DCAPIProtocol.OPENID4VP_V1_SIGNED,
                        )
                        // GRNET fork: Android's selector names the PID, not its format (the
                        // issuer's names are "PID (SD-JWT VC)", "PID (MSO Mdoc)"). A request asks
                        // for one format, so the selector shows one PID. In the wallet the PIDs
                        // keep the issuer's names, grouped under this one.
                        withCredentialTitles(
                            mapOf(
                                DocumentIdentifier.SdJwtPid.formatType to pidTitle,
                                DocumentIdentifier.MdocPid.formatType to pidTitle,
                            )
                        )
                    }

                    configureEtsiTrust {
                        loteLocations(loteLocations)
                        classifications(classifications)
                        loteSignerTrustAnchors(*loteSignerAnchors.toTypedArray())
                        relaxCertificateProfiles()
                        pkixRevocationPolicy(PkixRevocationPolicy.Disabled)
                    }

                    configureIssuerTrust {
                        // GRNET fork: the EU lists, then GRNET's own CAs. See GrnetTrust.
                        trustSource(grnetTrust.source)
                        classifications(classifications)
                        policy {
                            default(TrustPolicy.Action.INFORM)
                            forContext(VerificationContext.PID, TrustPolicy.Action.ENFORCE)
                        }
                        requireSignedMetadata()
                        configureIssuerRegistrationPolicy(
                            if (isRegistrationCheckEnabled) {
                                IssuerRegistrationPolicy.Enabled
                            } else {
                                IssuerRegistrationPolicy.Disabled
                            }
                        )
                    }

                    configureDocumentStatusResolver {
                        configureTrust {
                            policy {
                                default(TrustPolicy.Action.INFORM)
                            }
                        }
                    }

                    configureReaderAuthentication {
                        // GRNET fork: the EU lists, then GRNET's anchors, as for issuers. Not
                        // trustedCertificates(), which would replace the lists, not add to them.
                        trustSource(grnetTrust.source)
                        setEnforcement(readerAuthenticationEnforcement)
                    }

                    configureWrpRegistrationPolicy(
                        if (isRegistrationCheckEnabled) {
                            WrpRegistrationPolicy.Enabled
                        } else {
                            WrpRegistrationPolicy.Disabled
                        }
                    )
                }
            }
            return _config!!
        }

    // GRNET fork: the issuers come from the issuerUrls build argument, one
    // VciConfig each, with the settings upstream uses for every entry. See
    // AndroidLibraryConventionPlugin for the argument and its defaults.
    override val issuersConfig: List<VciConfig>
        get() = BuildConfig.ISSUER_URLS
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { index, issuerUrl ->
                VciConfig(
                    issuerUrl = issuerUrl,
                    // As upstream: its dev backend serves its logos from eudiw.dev.
                    logoOrigins = if (issuerUrl == UPSTREAM_DEV_BACKEND) {
                        listOf("https://eudiw.dev")
                    } else {
                        emptyList()
                    },
                    config = OpenId4VciManager.Config.Builder()
                        .withClientAuthenticationType(
                            OpenId4VciManager.ClientAuthenticationType.AttestationBased(
                                clientId = "eudiw-abca"
                            )
                        )
                        .withAuthFlowRedirectionURI(BuildConfig.ISSUE_AUTHORIZATION_DEEPLINK)
                        .withParUsage(OpenId4VciManager.Config.ParUsage.IF_SUPPORTED)
                        .withDPopConfig(DPopConfig.Default)
                        .withSupportedCredentialReusePolicies(
                            CredentialReusePolicies.Supported(
                                policyTypes = setOf(
                                    EudiReusePolicyType.RotatingBatch,
                                    EudiReusePolicyType.OnceOnly,
                                    EudiReusePolicyType.LimitedTime,
                                )
                            )
                        )
                        .build(),
                    order = index
                )
            }

    // GRNET fork: a WE BUILD SCA-Card (DPC) key signs payments, so it is unlocked by biometrics
    // or the device's screen lock at every use (rb-sca-card-dpc; TS12). Our issuer's type and
    // the WE BUILD base type.
    override val userAuthenticatedKeyTypes: Set<String>
        get() = setOf(
            "https://demo.eudiw.grnet.gr/issuer/credentials/sca/card-dpc/1.0",
            "https://webuildconsortium.eu/sca/sca-card-dpc/1.0",
        )

    override val documentIssuanceConfig: DocumentIssuanceConfig
        get() = DocumentIssuanceConfig(
            defaultPolicy = CredentialPolicy.RotatingBatch(
                numberOfCredentials = 1,
                reissueTriggerLifetimeLeft = 24.hours
            ),
            documentSpecificPolicies = mapOf(
                DocumentIdentifier.MdocPid to CredentialPolicy.OnceOnly(
                    numberOfCredentials = 60,
                    reissueTriggerUnused = 2
                ),
                DocumentIdentifier.SdJwtPid to CredentialPolicy.OnceOnly(
                    numberOfCredentials = 60,
                    reissueTriggerUnused = 2
                ),
            ),
            reissuanceRule = ReIssuanceRule(
                backgroundInterval = 15.minutes
            )
        )

    // GRNET fork: from the walletProviderUrl build argument.
    override val walletProviderHost: String
        get() = BuildConfig.WALLET_PROVIDER_URL

    private companion object {
        /** Upstream's dev issuer backend, one of the issuerUrls defaults. */
        const val UPSTREAM_DEV_BACKEND = "https://dev.issuer-backend.eudiw.dev"
    }
}