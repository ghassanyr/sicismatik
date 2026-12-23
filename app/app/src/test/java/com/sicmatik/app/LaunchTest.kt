package com.sicmatik.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.sicmatik.app.data.Api
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val server = TestServer(18096)

class LaunchTestApp : SicmatikApp() {
    override fun createApi(loadToken: () -> String?, saveToken: (String?) -> Unit) =
        Api(server.url, TestServer.KEY, Api.baseClient().build(), loadToken, saveToken)

    override fun startPush() = repository.setPushToken("test-phone")
}

/** The real activity from a cold first start: take a free spot, log something, find it on the server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    @OptIn(ExperimentalTestApi::class)
    @Test
    @Config(application = LaunchTestApp::class, qualifiers = "tr-rTR-w393dp-h852dp-xhdpi")
    fun `first start to first shit`() {
        server.create()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                compose.waitUntilAtLeastOneExists(hasText("Boş yer"), 10_000)
                compose.onAllNodes(hasText("Boş yer"))[0].performClick()
                compose.waitUntilAtLeastOneExists(hasSetTextAction(), 5_000)
                compose.onNode(hasSetTextAction()).performTextInput("Şükrü")
                compose.onNode(hasText("Kaydet")).performClick()
                compose.waitUntilAtLeastOneExists(hasContentDescription("Sıçtım, +3"), 10_000)
                compose.onNode(hasContentDescription("Sıçtım, +3")).performSemanticsAction(SemanticsActions.OnClick)
                compose.waitUntilAtLeastOneExists(hasText("Şükrü sıçtı"), 5_000)
                val repository = ApplicationProvider.getApplicationContext<SicmatikApp>().repository
                compose.waitUntil(10_000) { repository.logs.value.values.singleOrNull()?.rev == 0 }
                assertEquals("Şükrü", repository.players.value.first().name)
                assertEquals(listOf("test-phone 111111"), server.devices())
            }
        } finally {
            server.destroy()
        }
    }

    /** Only reads. LIVE=1 ./test.sh LaunchTest */
    @Test
    @Config(application = android.app.Application::class)
    fun `the built-in certificate and key open the real server`() = runBlocking {
        assumeTrue(System.getenv("LIVE") != null)
        val certificate = ApplicationProvider.getApplicationContext<android.app.Application>().resources.openRawResource(R.raw.sicmatik_cert)
        var token: String? = null
        val api = Api(BuildConfig.SERVER, BuildConfig.GROUP_KEY, Api.client(certificate), { token }, { token = it })
        assertEquals(4, api.players().size)
    }
}
