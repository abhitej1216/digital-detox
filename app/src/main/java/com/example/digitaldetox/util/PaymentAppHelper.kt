package com.example.digitaldetox.util

/**
 * Identifies UPI, digital wallet, and banking apps as well as system payment/biometric
 * sheets so Digital Detox never interrupts payments or triggers Nighttime Detox on them.
 */
object PaymentAppHelper {

    private val exactPaymentPackages = setOf(
        // UPI & Wallets (India & Global)
        "com.google.android.apps.nbu.paisa.user", // Google Pay (India / Tez)
        "com.google.android.apps.walletnfcrel",   // Google Wallet
        "com.phonepe.app",                        // PhonePe
        "com.phonepe.app.business",               // PhonePe Business
        "net.one97.paytm",                        // Paytm
        "com.paytm.business",                     // Paytm for Business
        "in.org.npci.upiapp",                     // BHIM
        "com.dreamplug.androidapp",               // CRED
        "com.mobikwik_new",                       // MobiKwik
        "com.freecharge.android",                 // Freecharge
        "com.amazon.mShop.android.shopping",      // Amazon (Amazon Pay flows)
        "in.amazon.mShop.android.shopping",       // Amazon India
        "indwin.c3.shareapp",                     // Slice
        "money.jupiter",                          // Jupiter
        "com.epifi.paisa",                        // Fi Money
        "com.naviapp",                            // Navi
        "org.altruist.BajajExperia",              // Bajaj Finserv
        "com.nextbillion.groww",                  // Groww
        "com.zerodha.kite3",                      // Zerodha Kite
        "com.paypal.android.p2pmobile",           // PayPal
        "com.venmo",                              // Venmo
        "com.squareup.cash",                      // Cash App
        "com.samsung.android.spay",               // Samsung Pay / Wallet
        "com.samsung.android.samsungpay.gear",
        // Major Indian & Global Banks
        "com.sbi.lotusintouch",                   // SBI YONO
        "com.sbi.SBIFreedomPlus",                 // YONO Lite SBI
        "com.snapwork.hdfc",                      // HDFC Bank
        "com.enstage.wibmo.hdfc",                 // HDFC PayZapp
        "com.csam.icici.bank.imobile",            // ICICI iMobile Pay
        "com.axis.mobile",                        // Axis Mobile
        "com.msf.kbank.mobile",                   // Kotak Mobile Banking
        "com.kotak811mobilebankingapp.instan",     // Kotak811
        "com.Version1",                           // PNB ONE
        "com.bankofbaroda.mconnect",              // bob World
        "com.canarabank.mobility",                // Canara ai1
        "com.infrasofttech.CentralBank",          // Cent Mobile
        "com.unionbank.ecommerce.mobile.android", // Vyom
        "com.fss.indus",                          // IndusMobile
        "com.idfcfirstbank.optimus",              // IDFC FIRST
        "com.rblbank.mobank",                     // RBL MoBank
        "in.co.bankofmaharashtra.mahamobile",     // MahaMobile
        "com.federalbank.fedmobile",              // FedMobile
        "com.yesbank"                             // IRIS by YES Bank
    )

    private val paymentPackagePrefixes = listOf(
        "com.sbi.",
        "com.csam.icici",
        "com.kotak.",
        "com.axis.",
        "com.bankofbaroda.",
        "com.canarabank.",
        "com.unionbank.",
        "com.indusind.",
        "com.idfcfirstbank.",
        "com.yesbank",
        "com.paypal.",
        "com.revolut.",
        "com.transferwise.",
        "com.phonepe.",
        "net.one97.paytm"
    )

    private val paymentKeywords = listOf(
        ".upi",
        "upi.",
        ".bank",
        "bank.",
        "banking",
        "paytm",
        "phonepe",
        "bhim",
        "yono",
        "imobile",
        "hdfc",
        "icici",
        "kotak",
        "wallet",
        "paisa",
        "razorpay"
    )

    private val systemPaymentAndAuthPackages = setOf(
        "com.android.intentresolver",
        "com.google.android.gms",
        "com.android.vending",
        "com.miui.securitycenter",
        "com.miui.biometric",
        "com.samsung.android.biometrics.app.setting"
    )

    fun isPaymentOrBankingApp(packageName: String): Boolean {
        val pkg = packageName.lowercase()
        if (pkg in exactPaymentPackages) return true
        if (paymentPackagePrefixes.any { pkg.startsWith(it) }) return true
        return paymentKeywords.any { pkg.contains(it) }
    }

    fun isSystemPaymentOrAuthOverlay(packageName: String): Boolean {
        return packageName in systemPaymentAndAuthPackages
    }
}
