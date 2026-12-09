package org.kalavidhanam.sandhya

import org.junit.Assert.assertEquals
import org.junit.Test

class TransliteratorTest {
    private val s = "ब्राह्म-मुहूर्तः\nरश्मिमन्तं समुद्यन्तं देवासुरनमस्कृतम्।"

    @Test fun telugu() = assertEquals("బ్రాహ్మ-ముహూర్తః\nరశ్మిమన్తం సముద్యన్తం దేవాసురనమస్కృతమ్।", Transliterator.convert(s, AppLang.TE))
    @Test fun kannada() = assertEquals("ಬ್ರಾಹ್ಮ-ಮುಹೂರ್ತಃ\nರಶ್ಮಿಮನ್ತಂ ಸಮುದ್ಯನ್ತಂ ದೇವಾಸುರನಮಸ್ಕೃತಮ್।", Transliterator.convert(s, AppLang.KN))
    @Test fun odia() = assertEquals("ବ୍ରାହ୍ମ-ମୁହୂର୍ତଃ\nରଶ୍ମିମନ୍ତଂ ସମୁଦ୍ୟନ୍ତଂ ଦେବାସୁରନମସ୍କୃତମ୍।", Transliterator.convert(s, AppLang.OR))
    @Test fun tamil() = assertEquals("ப்³ராஹ்ம-முஹூர்தஃ\nரஶ்மிமந்தம் ஸமுத்³யந்தம் தே³வாஸுரநமஸ்க்ருதம்।", Transliterator.convert(s, AppLang.TA))
    @Test fun iast() = assertEquals("brāhma-muhūrtaḥ\nraśmimantaṃ samudyantaṃ devāsuranamaskṛtam|", Transliterator.convert(s, AppLang.EN))
    @Test fun hindiUnchanged() = assertEquals(s, Transliterator.convert(s, AppLang.HI))
}
