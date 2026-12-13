package app.vsmobile.lang

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The real APK assets, opened through the app's AssetManager. */
@RunWith(RobolectricTestRunner::class)
class BundledLemmasTest {
    private val registry = LemmatizerRegistry(
        openAsset = { ApplicationProvider.getApplicationContext<Context>().assets.open(it) },
    )

    private fun check(code: String, form: String, lemma: String) = runBlocking {
        val lemmas = registry.forLanguage(code)!!.lemmas(form)
        assertTrue("$code $form -> $lemmas", lemma in lemmas)
    }

    @Test fun frenchVaisIsAller() = check("fr", "vais", "aller")
    @Test fun spanishSoyIsSer() = check("es", "soy", "ser")
    @Test fun italianSonoIsEssere() = check("it", "sono", "essere")
    @Test fun russianBylIsByt() = check("ru", "был", "быть")
}
