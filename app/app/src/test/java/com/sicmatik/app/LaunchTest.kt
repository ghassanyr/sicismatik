package com.sicmatik.app

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.sicmatik.app.data.Api
import com.sicmatik.app.data.Google
import com.sicmatik.app.data.GoogleIdentity
import com.sicmatik.app.ui.map.Tiles
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val server = TestServer(18096)

class LaunchTestApp : SicmatikApp() {
    override fun createApi(loadToken: () -> String?, saveToken: (String?) -> Unit) =
        Api(server.url, Api.client(), loadToken, saveToken)

    override val google = Google { GoogleIdentity(server.idToken("sukru"), "Şükrü") }

    override val tiles = Tiles({ _, _, _ -> null })

    override fun startPush() = repository.setPushToken("test-phone")
}

/** The real activity from a cold first start: sign in, log something, find it on the server. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val repository get() = ApplicationProvider.getApplicationContext<SicmatikApp>().repository

    @OptIn(ExperimentalTestApi::class)
    private fun signIn() {
        compose.waitUntilAtLeastOneExists(hasText("Google ile devam et"), 10_000)
        compose.onNode(hasText("Google ile devam et")).performClick()
    }

    /** Someone new: two boxes, and no way around either of them. */
    @OptIn(ExperimentalTestApi::class)
    private fun agree() {
        compose.waitUntilAtLeastOneExists(hasText("Başlamadan önce"), 10_000)
        assertEquals("0", server.sql("select count(*) from users where google_sub = 'sukru'"))
        for (box in listOf("Kullanım koşullarını kabul ediyorum.", "18 yaşında veya daha büyüğüm.")) {
            compose.onNode(hasText("Kabul et ve başla")).assertIsNotEnabled()
            compose.onNode(hasText(box, substring = true)).assertIsOff().performScrollTo().performClick()
        }
        compose.onNode(hasText("Kabul et ve başla")).performClick()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    @Config(application = LaunchTestApp::class, qualifiers = "tr-rTR-w393dp-h852dp-xhdpi")
    fun `first start to first shit`() {
        server.create()
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                signIn()
                agree()
                compose.waitUntilAtLeastOneExists(hasContentDescription("Sıçtım, +3"), 10_000)
                compose.onNode(hasText("Şimdilik yalnızsın")).assertExists()
                compose.onNode(hasContentDescription("Sıçtım, +3")).performSemanticsAction(SemanticsActions.OnClick)
                compose.waitUntilAtLeastOneExists(hasText("Şükrü sıçtı"), 5_000)
                compose.waitUntil(10_000) { repository.logs.value.values.singleOrNull()?.rev == 0 }
                assertEquals("Şükrü", repository.crew.value!!.self.name)
                compose.waitUntil(10_000) { server.devices() == listOf("test-phone 111111") }

                // On the map, with a question before the first time.
                compose.onNode(hasText("Şükrü sıçtı")).performClick()
                fun tap(text: String) {
                    compose.waitUntilAtLeastOneExists(hasText(text, substring = true) and hasClickAction(), 5_000)
                    compose.onNode(hasText(text, substring = true) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
                }
                tap("Haritaya koy"); tap("Vazgeç")
                compose.onNode(hasText("Buraya koy")).assertDoesNotExist()
                tap("Haritaya koy"); tap("Devam et"); tap("Buraya koy")
                compose.waitUntilAtLeastOneExists(hasContentDescription("Haritadaki yeri değiştir"), 5_000)
                compose.onNode(hasContentDescription("Haritadaki yeri değiştir")).performSemanticsAction(SemanticsActions.OnClick)
                tap("Buraya koy")
                assertEquals("saved when the sheet closes", null, repository.logs.value.values.single().pin)
                compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
                compose.waitUntil(10_000) { repository.logs.value.values.single().run { pin != null && rev == 0 } }
                assertEquals("41.02 29", server.sql("select json_extract(pin, '$.lat')||' '||json_extract(pin, '$.lon') from logs"))
            }
        } finally {
            server.destroy()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    @Config(application = LaunchTestApp::class, qualifiers = "tr-rTR-w393dp-h852dp-xhdpi")
    fun `an invite link leads into the group, also when you still have to sign in`() {
        server.create()
        try {
            var token: String? = null
            val host = Api(server.url, Api.client(), { token }, { token = it })
            val code = runBlocking { host.signIn(server.idToken("ayca"), "Ayça", "Europe/Istanbul", agreed = true); host.group().inviteCode }
            val link = Intent(Intent.ACTION_VIEW, Uri.parse("${BuildConfig.SERVER}/j/$code"), ApplicationProvider.getApplicationContext(), MainActivity::class.java)
            ActivityScenario.launch<MainActivity>(link).use {
                compose.waitUntilAtLeastOneExists(hasText("Davetin hazır. Giriş yapınca gruba katılabilirsin."), 10_000)
                signIn()
                agree()
                compose.waitUntilAtLeastOneExists(hasSetTextAction() and hasText(code), 10_000)
                compose.onNode(hasText("Katıl") and hasClickAction()).performClick()
                compose.waitUntil(10_000) { repository.crew.value?.members?.map { it.name } == listOf("Ayça", "Şükrü") }
                compose.waitUntilDoesNotExist(hasText("Gruba katıl"), 5_000)
            }
        } finally {
            server.destroy()
        }
    }
}
