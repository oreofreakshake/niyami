package me.yazak.niyami.taxi

import android.content.Context
import me.yazak.niyami.engine.BmlCardPayClient
import me.yazak.niyami.taxi.data.EncryptedStore
import me.yazak.niyami.taxi.data.OkTaxiHttp
import me.yazak.niyami.taxi.data.TaxiClient
import me.yazak.niyami.taxi.data.TaxiHttp
import me.yazak.niyami.taxi.data.TaxiStore

/** What the taxi module needs, made once for the whole app. */
class TaxiServices private constructor(context: Context) {
    val store = makeStore(context)
    val client = TaxiClient(makeHttp(), store)

    companion object {
        /** Tests replace these before anything is opened, so that they can never order a taxi or touch a real session. */
        var makeHttp: () -> TaxiHttp = ::OkTaxiHttp
        var makeStore: (Context) -> TaxiStore = ::EncryptedStore

        var makeBank: () -> BmlCardPayClient = { BmlCardPayClient() }

        private var made: TaxiServices? = null

        @Synchronized
        fun get(context: Context) = made ?: TaxiServices(context.applicationContext).also { made = it }
    }
}
