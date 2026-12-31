package me.yazak.niyami

import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class BookingFlowTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val bank = BankFixture()
    private val posts = mutableListOf<String>()
    private val profileFile = "profiles-test-" + UUID.randomUUID()
    private var webMode = false
    private var shown by mutableStateOf(true)
    private var airportsFile = "airports-${UUID.randomUUID()}.json"
    private lateinit var navigation: WebViewClient
    private var expired = false
    private var delayConfirmation = false
    private var wantsTap = false
    private var refusesBooking = false
    private var losesAnswers = false
    private var searchFails = ""
    private lateinit var booking: Booking

    // What a form sends can't be seen from here, so the page notes it.
    private val recordForms =
        """const submit=HTMLFormElement.prototype.submit;
        HTMLFormElement.prototype.submit=function(){
          document.cookie="niyamitest="+encodeURIComponent(new URLSearchParams(new FormData(this)))+";path=/;max-age=60";
          submit.call(this);
        };"""

    // Serve every document locally, including the merchant return. No airline,
    // issuer, or payment request in this suite can leave the test transports.
    private val browser =
        object : WebViewClient() {
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail) =
                navigation.onRenderProcessGone(view, detail)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                navigation.shouldOverrideUrlLoading(view, request)

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse {
                val html =
                    when (request.url.host) {
                        "maldivian.aero" ->
                            if (request.url.path == "/EXTMPI/payment.action")
                                """
                            <div id="mpi-content" class="invisible">
                            <form id="form-submit" action="${bank.gateway}?t=x" method="get">
                              <input type="checkbox" id="terms_agree"><input id="btn-submit" type="submit" value="Proceed to Payment">
                            </form></div>
                            <script>
                            // Like the airline's own: ready late, the first try fails, and it cancels when left open.
                            setTimeout(() => {
                              const form = document.querySelector('#form-submit'), button = document.querySelector('#btn-submit');
                              document.querySelector('#mpi-content').className = '';
                              let told = 0;
                              form.addEventListener('submit', e => {
                                e.preventDefault();
                                if (!document.querySelector('#terms_agree').checked) return;
                                button.disabled = true;
                                setTimeout(() => {
                                  button.disabled = false;
                                  if (++told > 1) { form.submit(); setTimeout(() => location.href = 'https://book.maldivian.aero/cancelled', 3000); }
                                }, 300);
                              });
                            }, 1200);
                            </script>
                        """
                            else
                                """
                <html><body>
                <script>window.jQuery=()=>({trigger:()=>{}});const ibe={init:()=>{}};
                ibe.init({"MLE":["Male","MV"],"GAN":["Gan","MV"]},{"MLE":"GAN","GAN":"MLE"});</script>
                <form id="ibe-search" action="https://book.maldivian.aero/results" method="get">
                  <input id="seldcity1" name="from"><input id="selacity1" name="to">
                  <input id="selddate1" name="date">${if (wantsTap) """<h1>Airline page</h1><div><div class="cf-turnstile"><button type="button" id="tap"
                      onclick="document.querySelector('[name=cf-turnstile-response]').value='fixture'">I am a person</button></div></div>""" else ""}
                  <input name="cf-turnstile-response" value="${if (wantsTap) "" else "fixture"}">
                </form></body></html>"""
                        "book.maldivian.aero" ->
                            if (request.url.path == "/cancelled") {
                                posts.add("cancelled")
                                ""
                            } else if (request.url.path.orEmpty().contains("BookTripPlan.action")) {
                                posts.add("BookTripPlan")
                                val sent = URLDecoder.decode(CookieManager.getInstance().getCookie("https://book.maldivian.aero/").orEmpty().substringAfter("niyamitest=").substringBefore(";"), "UTF-8")
                                check(listOf("PAGE_TICKET=hold", "REC_LOC=TEST01", "PAYMENT_TYPE=EXT").all { it in sent }) { sent }
                                if (refusesBooking)
                                    """<script>window.pageDefinitionConfig={"pageId":"PURC","pageData":{"errorList":{"globalErrors":{"E":[{"localizedMessage":"Seats are gone."}]}}}};</script>"""
                                else
                                    """<form action="https://maldivian.aero/EXTMPI/payment.action" method="post"
                            onsubmit="event.preventDefault();location.href=this.action"><input name="ENC" value="signed"></form>"""
                            } else if (request.url.path == "/results") {
                                if (
                                    request.url.getQueryParameter("from") != "MLE" ||
                                        request.url.getQueryParameter("to") != "GAN"
                                )
                                    "Invalid route"
                                else if (searchFails.isNotEmpty())
                                    """<script>window.pageDefinitionConfig={"pageId":"GERR","pageData":{"errorList":{"globalErrors":{"E":[$searchFails]}},"business":{}}};</script>"""
                                else
                                    """
                    <script>
                    $recordForms
                    window.fetch=async (url,req) => {
                        if (req.body.get("PAGE_TICKET")!=="first" || req.body.get("FLIGHT_ID_1")!=="F1") throw Error();
                        return new Response(JSON.stringify({"sessionId":"current","data":{"pageTicket":"price","business":{"Price":{},"ListItineraryView":{"listItineraryElem":[{"cabin":"Y"}]},"TravellerList":{"Travellers":[{"Id":"7","Type":{"code":"ADT","singularLabel":"Adult"}}]}}}}));
                    };
                    const setup={"requestParameters":{"SITE":"fixture"}};
                    const path=";jsessionid=test-session";
                    window.pageDefinitionConfig={"pageId":"FPOW","pageData":{"pageTicket":"first","business":{
                    "Search":{"tripType":"OW","pricingType":"amount"},"Availability":{"recommendationList":[
                    {"recoId":"R1","recoAmount":{"totalAmount":1687,"currency":{"code":"MVR"}},"bounds":[{"flightGroupList":[{"flightId":"F1"}]}]}]}}}};
                    </script>"""
                            } else
                                """<script>window.pageDefinitionConfig={"pageId":"CONF","pageData":{"business":{"PAYMENT":{"recLoc":"PAID01"}}}};</script>"""
                        "transaction.merchants.bankofmaldives.com.mv" ->
                            if (delayConfirmation) "Payment received"
                            else
                                """<script>location.replace("https://book.maldivian.aero/confirmed")</script>"""
                        else -> ""
                    }
                return WebResourceResponse("text/html", "UTF-8", html.byteInputStream())
            }
        }

    private fun connect(url: URL) =
        object : HttpURLConnection(url) {
            val body = ByteArrayOutputStream()

            override fun getOutputStream() = body

            override fun connect() {}

            override fun usingProxy() = false

            override fun disconnect() {}

            override fun getHeaderFields() = emptyMap<String, List<String>>()

            override fun getResponseCode() = 200

            override fun getInputStream(): java.io.InputStream {
                val fields =
                    body.toString("UTF-8").split("&").associate {
                        it.substringBefore("=") to
                            URLDecoder.decode(it.substringAfter("="), "UTF-8")
                    }
                val action = url.path.substringAfterLast('/').substringBefore(".action")
                posts.add(action)
                assertEquals("fixture", fields["SITE"])
                fun page(id: String, ticket: String) =
                    """
              <script>const page={"pageDefinitionConfig":{"pageId":"$id","pageData":{"pageTicket":"$ticket","business":{"PAYMENT":{"recLoc":"TEST01"}}}}};</script>"""
                return when (action) {
                    "AjaxCall" -> {
                        if (expired) {
                            expired = false
                            return "<html>Session expired</html>".byteInputStream()
                        }
                        assertEquals("first", fields["PAGE_TICKET"])
                        assertEquals("F1", fields["FLIGHT_ID_1"])
                        assertEquals("R1", fields["RECOMMENDATION_ID_1"])
                        """{"sessionId":"current","data":{"pageTicket":"price","business":{"Price":{},"ListItineraryView":{"listItineraryElem":[{"cabin":"Y"}]},"TravellerList":{"Travellers":[{"Id":"7","Type":{"code":"ADT","singularLabel":"Adult"}}]}}}}"""
                    }
                    "AddElementsTravellerInformation" -> {
                        assertTrue(url.path.endsWith(";jsessionid=current"))
                        assertEquals("price", fields["PAGE_TICKET"])
                        assertEquals("Y", fields["CABIN"])
                        page("ALPI", "passenger")
                    }
                    "AddElementsAPIS" -> {
                        assertEquals("passenger", fields["PAGE_TICKET"])
                        assertEquals("Sample", fields["FIRST_NAME_7"])
                        assertEquals("test@example.org", fields["CONTACT_POINT_EMAIL_1"])
                        page("APIS", "contact")
                    }
                    "AddElementsDynamicCatalogFromAPIS" -> {
                        assertEquals("contact", fields["PAGE_TICKET"])
                        assertEquals(
                            "TEST1234",
                            fields["IDENTITY_DOCUMENT_NUMBER_7_PSPT_BK_GLOBAL_DEFAULT_1"],
                        )
                        page("DFSR", "docs")
                    }
                    "AddDynamicCatalogSelectionToTripPlan" -> {
                        assertEquals("docs", fields["PAGE_TICKET"])
                        assertEquals("BOOK", fields["ACTION"])
                        page("PURC", "hold")
                    }
                    else -> error("Unexpected airline request")
                }.byteInputStream()
            }
        }

    private fun launch(whole: Boolean = false, day: Boolean = true) {
        ui.setContent {
            val scope = rememberCoroutineScope()
            booking = remember {
                val web =
                    object : WebView(ui.activity) {
                        // As browser 159 does with a question that is open when the page is replaced.
                        override fun evaluateJavascript(script: String, result: android.webkit.ValueCallback<String>?) =
                            super.evaluateJavascript(script, if (losesAnswers && "submit()" in script) null else result)

                        override fun postUrl(url: String, postData: ByteArray) {
                            // Android does not expose POST bodies to shouldInterceptRequest.
                            // Consume the form locally before a browser request can be sent.
                            val html =
run {
                                    val fake = connect(URL(url))
                                    fake.outputStream.write(postData)
                                    fake.inputStream.bufferedReader().readText()
                                }
                            loadDataWithBaseURL(url, "<script>$recordForms</script>$html", "text/html", "utf-8", url)
                        }
                    }
                val engine = Engine(web, ::connect)
                navigation = web.webViewClient
                engine.native = !webMode
                engine.web.webViewClient = browser
                engine.dress = { it.webViewClient = browser }
                Booking(
                    engine,
                    scope,
                    PassengerStore(ui.activity, profileFile),
                    FlightTickets(ui.activity, "$profileFile-flights"),
                    { Bank(bank.client, askEvery = 100) },
                    java.io.File(ui.activity.filesDir, airportsFile),
                )
            }
            if (whole) Home(booking) { androidx.lifecycle.ViewModelProvider(ui.activity)[me.yazak.niyami.rtl.RtlModel::class.java] } else App(booking, shown)
        }
        if (day) ui.runOnIdle { booking.departPicked = true }
    }

    private fun waitFor(text: String) {
        ui.waitUntil(15000) {
            ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() ||
                booking.error.isNotBlank()
        }
        assertEquals("", booking.error)
        ui.onNodeWithText(text).assertExists()
    }

    private fun fill(label: String, value: String) {
        ui.onNode(hasText(label) and hasSetTextAction())
            .performScrollTo()
            .performTextReplacement(value)
    }

    @org.junit.After
    fun cleanup() {
        keepsPageFor = 45_000
        java.io.File(ui.activity.filesDir, airportsFile).delete()
        ui.activity.noBackupFilesDir.resolve(profileFile).delete()
        ui.activity.noBackupFilesDir.resolve("$profileFile-flights").delete()
    }

    @Test
    fun tripAndPassengerControlsRespectReturnAndInfantLimits() {
        launch(day = false)
        waitFor("Search Flights")
        // It is the only home screen, so nothing leads back from it.
        ui.onNodeWithContentDescription("Home").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back").assertDoesNotExist()
        waitFor("Search Flights")
        ui.onNodeWithText("From").performClick()
        ui.onNodeWithContentDescription("Search").performTextInput("GAN")
        ui.onNode(hasText("Gan") and isSelectable()).performClick()
        ui.runOnIdle {
            assertEquals("GAN", booking.from)
            assertEquals("MLE", booking.to)
        }
        ui.onNodeWithContentDescription("Swap").performClick()
        ui.runOnIdle {
            assertEquals("MLE", booking.from)
            assertEquals("GAN", booking.to)
        }
        val date = booking.date.format(java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy"))
        // Nothing is searched for before a day is chosen.
        ui.onNodeWithText("Search Flights").performScrollTo().performClick()
        ui.onNodeWithText(date).assertDoesNotExist()
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithText(date).assertExists()
        ui.runOnIdle { assertEquals("", booking.busy) }
        ui.onNodeWithText("1 Person").performClick()
        ui.onNodeWithContentDescription("Remove Adults").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Add Infants").performClick()
        ui.onNodeWithContentDescription("Add Infants").assertIsNotEnabled()
        ui.onNodeWithContentDescription("Add Adults").performClick()
        ui.onNodeWithContentDescription("Add Infants").performClick()
        ui.onNodeWithContentDescription("Remove Adults").performClick()
        ui.onNodeWithContentDescription("Add Children").performClick()
        ui.onNodeWithText("Done").performClick()
        ui.onNodeWithText("3 People").assertExists()
        ui.onNodeWithText("One way").performClick()
        ui.onNodeWithText("Return").assertExists()
        // The way back starts on the same day.
        ui.onAllNodesWithText(date).assertCountEquals(2)
        ui.onNodeWithText("Search Flights").performScrollTo().performClick()
        waitFor("Select Flight")
        ui.onNodeWithText("Economy").assertHasNoClickAction()
        assertTrue(posts.isEmpty())
    }

    @Test
    fun theAirlinePageIsUnloadedOnOtherPagesAndASearchStillWorks() {
        keepsPageFor = 500
        launch()
        waitFor("Search Flights")
        fun url() = ui.runOnUiThread<String?> { booking.engine.web.url }
        fun waitForUrl(start: String) = ui.waitUntil(15000) { url().orEmpty().startsWith(start) }
        waitForUrl("https://maldivian.aero")
        ui.runOnUiThread { shown = false }
        waitForUrl("about:blank")
        ui.runOnUiThread { shown = true }
        waitForUrl("https://maldivian.aero")
        // Also when it was unloaded and is not back yet.
        ui.runOnUiThread { booking.engine.stop(); booking.engine.web.loadUrl("about:blank") }
        waitForUrl("about:blank")
        ui.onNodeWithText("Search Flights").performScrollTo().performClick()
        waitFor("Select Flight")
        // Never during a booking.
        ui.runOnUiThread { shown = false }
        ui.waitForIdle()
        assertTrue(url().orEmpty(), !url().orEmpty().startsWith("about:"))
    }

    @Test
    fun anotherSearchIsReadyWhileTheResultsShow() {
        launch()
        waitFor("Search Flights")
        ui.onNodeWithText("Search Flights").performScrollTo().performClick()
        waitFor("Select Flight")
        val results = booking.engine.web
        ui.waitUntil(15000) { booking.engine.next != null && !booking.engine.checking }
        val ready = booking.engine.next
        // Booking goes on from the page of the results.
        assertTrue(booking.engine.web === results)
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Search Flights")
        ui.waitUntil(15000) { booking.engine.web === ready && booking.engine.next == null }
        ui.onNodeWithText("Search Flights").performScrollTo().performClick()
        waitFor("Select Flight")
        // Once a flight is chosen, there is nothing to get ready for.
        ui.waitUntil(15000) { booking.engine.next != null }
        ui.onNodeWithText("Economy").performScrollTo()
        ui.runOnUiThread { booking.select(booking.offers.first()) }
        ui.waitUntil(15000) { booking.screen == Screen.Details || booking.error.isNotBlank() }
        assertEquals("", booking.error)
        assertEquals(null, booking.engine.next)
    }

    @Test
    fun theAirlinesErrorPageIsAnsweredAtOnce() {
        searchFails = """{"code":"9200","message":"We are unable to find departing flights. (9200 [17601])"}"""
        launch()
        waitFor("Search Flights")
        ui.onNodeWithText("Search Flights").performClick()
        waitFor("No flights on that date. Try another day.")
        ui.runOnUiThread { booking.back() }
        searchFails = """{"code":"1","message":"The system is busy. (1 [2])"}"""
        ui.onNodeWithText("Search Flights").performClick()
        ui.waitUntil(15000) { booking.error.isNotBlank() }
        ui.runOnUiThread {
            assertEquals("Maldivian couldn't search: The system is busy. Try again in a moment.", booking.error)
            assertEquals(Screen.Search, booking.screen)
        }
    }

    @Test
    fun anAnswerThatNeverComesDoesNotStopASearch() {
        losesAnswers = true
        launch()
        waitFor("Search Flights")
        ui.onNodeWithText("Search Flights").performClick()
        waitFor("MVR 1,687")
    }

    @Test
    fun theAppOutlivesTheAirlinePage() {
        launch()
        waitFor("Search Flights")
        val first = booking.engine.web
        ui.waitUntil(15000) { ui.runOnUiThread<String?> { first.url }.orEmpty().startsWith("https://maldivian.aero") }
        // Makes Android close the page as it does when memory runs out.
        ui.runOnUiThread { first.loadUrl("chrome://crash") }
        ui.waitUntil(15000) { booking.engine.web !== first }
        ui.onNodeWithText("Search Flights").assertExists()
        assertEquals("", booking.error)
    }

    @Test
    fun theAppOutlivesThePagesItOpenedAhead() {
        launch()
        waitFor("Search Flights")
        ui.onNodeWithText("Search Flights").performScrollTo().performClick()
        waitFor("Select Flight")
        ui.waitUntil(15000) { booking.engine.next != null }
        // All pages share one process, so they go together.
        val ahead = booking.engine.next!!
        ui.runOnUiThread { ahead.loadUrl("chrome://crash") }
        ui.waitUntil(20000) { booking.engine.next !== ahead }
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        waitFor("Search Flights")
        ui.onNodeWithText("Search Flights").performScrollTo().performClick()
        waitFor("Select Flight")
    }

    @Test
    fun theAirportsOfTheLastTimeShowAtOnce() {
        java.io.File(ui.activity.filesDir, airportsFile).writeText("""{"airports":{"MLE":["Male"],"HAQ":["Hanimaadhoo"]},"routes":{"MLE":"HAQ","HAQ":"MLE"}}""")
        launch()
        ui.runOnUiThread {
            assertEquals("HAQ", booking.to)
            assertEquals("", booking.busy)
        }
        // The airline's own list takes their place.
        ui.waitUntil(15000) { "GAN" in booking.airports }
        assertEquals("GAN", booking.to)
        assertTrue("GAN" in java.io.File(ui.activity.filesDir, airportsFile).readText())
    }

    @Test
    fun savedPassengerEditAutofillAndDelete() {
        launch(whole = true)
        waitFor("Search Flights")
        ui.onNodeWithContentDescription("Account").performClick()
        ui.onNodeWithText("Clear cookies").assertExists()
        ui.onNodeWithText("Saved passengers").performClick()
        ui.onNodeWithText("Add passenger").performClick()
        ui.onNodeWithText("Save").assertIsNotEnabled()
        fill("First name", "Example")
        ui.onNodeWithText("Save").assertIsEnabled().performClick()
        ui.onNodeWithText("Example", substring = true).performClick()
        fill("Last name", "Traveller")
        fill("Document number", "TEST1234")
        fill("Mobile", "1234567")
        fill("Email", "test@example.org")
        ui.onNodeWithText("Save").performClick()
        ui.onNodeWithText("Example Traveller").assertExists()
        val reloaded = PassengerStore(ui.activity, profileFile)
        reloaded.load()
        assertEquals("Example Traveller", reloaded.people.single().name)
        assertFalse(
            ui.activity.noBackupFilesDir.resolve(profileFile).readText().contains("TEST1234")
        )
        ui.onNodeWithContentDescription("Back").performClick()
        // Back to where they were opened from.
        ui.onNodeWithText("Clear cookies").assertExists()
        // The bar comes back once the keyboard is gone.
        ui.waitUntil(5000) { ui.onAllNodesWithContentDescription("Home").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Home").performClick()
        ui.onNodeWithText("Search Flights").performClick()
        waitFor("Select Flight")
        ui.onNodeWithText("Economy").performClick()
        waitFor("Passengers")
        ui.onNodeWithContentDescription("Saved passengers").performClick()
        ui.onNodeWithText("Example Traveller").performClick()
        ui.onNodeWithText("Continue to review").assertIsEnabled()
        ui.onNodeWithContentDescription("Saved passengers").performClick()
        ui.onNodeWithText("Manage saved passengers").performClick()
        ui.onNodeWithContentDescription("Delete").performClick()
        ui.onNodeWithText("Example Traveller").assertDoesNotExist()
        val empty = PassengerStore(ui.activity, profileFile)
        empty.load()
        assertTrue(empty.people.isEmpty())
    }

    @Test
    fun expiredSessionRefreshesButNeverAutoSelects() {
        expired = true
        launch()
        waitFor("Search Flights")
        ui.onNodeWithText("Search Flights").performClick()
        waitFor("Select Flight")
        ui.onNodeWithText("Economy").performClick()
        ui.waitUntil(12000) { booking.error.isNotBlank() }
        ui.onNodeWithText("Those results had expired. Please pick your flight again.")
            .assertExists()
        ui.onNodeWithText("OK").performClick()
        assertEquals(listOf("AjaxCall"), posts)
        ui.onNodeWithText("Economy").performClick()
        waitFor("Passengers")
        assertEquals(listOf("AjaxCall", "AjaxCall"), posts)
    }

    @Test
    fun aCheckThatWantsATapShowsOnlyTheCheck() {
        wantsTap = true
        launch()
        waitFor("Search Flights")
        ui.onNodeWithText("Search Flights").performClick()
        ui.waitUntil(60000) { booking.browser || booking.error.isNotBlank() }
        waitFor("Confirm you're a person")
        fun page(code: String): String {
            var found: String? = null
            ui.runOnUiThread { booking.engine.web.evaluateJavascript(code) { found = it } }
            ui.waitUntil(5000) { found != null }
            return found!!
        }
        fun seen(what: String) = page("getComputedStyle(document.querySelector('$what')).visibility")
        assertEquals("\"hidden\"", seen("h1"))
        assertEquals("\"visible\"", seen("#tap"))
        Thread.sleep(1500)
        page("document.querySelector('#tap').click()")
        waitFor("Select Flight")
        assertFalse(booking.browser)
    }

    private fun throughReview() {
        launch()
        waitFor("Search Flights")
        ui.onNodeWithText("Search Flights").performClick()
        waitFor("Select Flight")
        ui.onNodeWithText("Economy").performClick()
        waitFor("Passengers")
        ui.onNodeWithText("Continue to review").assertIsNotEnabled()
        ui.onNodeWithText("Date of birth", substring = true).assertDoesNotExist()
        fill("First name", "1")
        ui.onNodeWithText("Use Latin letters.").assertExists()
        fill("First name", "Sample")
        fill("Last name", "Traveller")
        fill("Document number", "TEST1234")
        fill("Email", "test@example.org")
        fill("Mobile", "1234567")
        ui.onNodeWithText("Continue to review").assertIsEnabled().performClick()
        waitFor("Review your trip")
        ui.onNodeWithText("Continue to payment").assertIsNotEnabled()
        ui.onAllNodes(isToggleable())[1].performScrollTo().performClick()
        ui.onNodeWithText("Continue to payment").performClick()
        ui.onNodeWithText("Cancel").performClick()
        assertEquals(if (webMode) 3 else 4, posts.size)
        assertTrue(bank.steps.isEmpty())
        ui.onNodeWithText("Continue to payment").performClick()
        ui.onNode(hasText("Continue to payment") and hasAnyAncestor(isDialog())).performClick()
    }

    @Test
    fun webViewHandoffSubmitsEachFormOnce() {
        webMode = true
        throughReview()
        waitFor("Card number")
        assertEquals(
            listOf(
                "AddElementsTravellerInformation",
                "AddElementsAPIS",
                "AddElementsDynamicCatalogFromAPIS",
                "AddDynamicCatalogSelectionToTripPlan",
                "BookTripPlan",
            ),
            posts,
        )
        assertFalse(booking.browser)
        assertEquals(listOf("/${bank.id}/paynow"), bank.steps)
        ui.onNodeWithContentDescription("Back").performClick()
        waitFor("Search Flights")
    }

    @Test
    fun aRefusedBookingSaysWhyAndIsNotSentAgain() {
        refusesBooking = true
        throughReview()
        ui.waitUntil(20000) { booking.error.isNotBlank() }
        assertTrue(booking.error, "Seats are gone." in booking.error && "TEST01" in booking.error)
        ui.onNodeWithText("OK").performClick()
        ui.onNodeWithText("Continue to payment").assertIsNotEnabled()
        assertEquals(1, posts.count { it == "BookTripPlan" })
        assertTrue(bank.steps.isEmpty())
    }

    @Test
    fun paymentSuccessDoesNotClaimMissingAirlineConfirmation() {
        bank.paidOnArrival = true
        delayConfirmation = true
        throughReview()
        ui.waitUntil(150000) { booking.screen == Screen.Confirmed || booking.error.isNotBlank() }
        waitFor("Payment received")
        ui.onNodeWithText("You're booked").assertDoesNotExist()
        ui.onNodeWithText("TEST01").assertExists()
        assertTrue(bank.steps.none { it.contains("public-client") })
    }

    @Test
    fun alreadyPaidSkipsCardAndNeverChargesAgain() {
        bank.paidOnArrival = true
        throughReview()
        waitFor("You're booked")
        assertTrue(bank.steps.none { it.contains("public-client") })
        assertEquals(1, posts.count { it == "BookTripPlan" })
    }

    @Test
    fun nativeBookingFromHomeThroughMerchantReturn() {
        bank.rejectFirstCode = true
        throughReview()
        waitFor("Card number")
        ui.onNodeWithText("Pay MVR 1,687.00").assertIsNotEnabled()
        fill("Card number", bank.card)
        fill("MM/YY", "0130")
        fill("CVV", "000")
        fill("Name on card", "Sample Traveller")
        ui.onNodeWithText("Pay MVR 1,687.00").performClick()
        waitFor("Where should the bank send your code?")
        ui.onNodeWithText("Email").performClick()
        waitFor("Confirm payment")
        ui.onNodeWithText("Submit").assertIsNotEnabled()
        ui.onNode(hasSetTextAction()).performTextInput("000000")
        ui.onNodeWithText("Submit").performClick()
        waitFor("That code wasn't accepted. Check it, or wait for a new one, and try again.")
        ui.onNode(hasSetTextAction()).performTextInput("000000")
        ui.onNodeWithText("Submit").performClick()
        waitFor("You're booked")
        ui.onNodeWithText("PAID01").assertExists()
        ui.onNodeWithText("Done").performClick()
        waitFor("Search Flights")
        ui.onNodeWithContentDescription("Maldivian, Male to Gan", substring = true).performScrollTo().performClick()
        ui.onAllNodesWithText("PAID01").onFirst().assertExists()
        ui.onNodeWithText("Booking reference").assertExists()
        ui.onNodeWithText("Paid, not confirmed yet").assertDoesNotExist()
        ui.onNodeWithText("Done").performClick()
        // It is still there the next time, and can't be read from the file.
        val kept = "$profileFile-flights"
        assertEquals(
            listOf("PAID01"),
            FlightTickets(ui.activity, kept).apply { load() }.all.map { it.reference },
        )
        val written = ui.activity.noBackupFilesDir.resolve(kept).readBytes()
        assertTrue("PAID01" !in String(written, Charsets.ISO_8859_1))
        assertEquals(1, posts.count { it == "BookTripPlan" })
        assertEquals(6, posts.size)
    }

    @Test
    fun theBarAtTheBottomIsOnFirstPagesOnly() {
        launch(whole = true)
        waitFor("Search Flights")
        ui.onNodeWithContentDescription("Activity").performClick()
        ui.onNodeWithText("Search Flights").assertDoesNotExist()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Search Flights").performClick()
        waitFor("Select Flight")
        ui.onNodeWithContentDescription("Account").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.onNodeWithContentDescription("Account").assertExists()
        ui.onNodeWithContentDescription("Taxi").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Where to?").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Flights").performClick()
        ui.waitUntil(5000) { ui.onAllNodesWithText("Search Flights").fetchSemanticsNodes().isNotEmpty() }
    }
}
