package com.pocketmind.core

/** What a step could do that is hard to take back. */
enum class Risk(val question: String) {
    PAYMENT("This could spend or move money."),
    SENDING("This could send or publish something."),
    DELETING("This could delete something."),
    ACCOUNT("This could change your account, security or permissions."),
    UNKNOWN("PocketMind can't tell what this button does."),
}

/** Steps that only the user can do. */
enum class Gate(val message: String, val always: Boolean) {
    LOGIN("This screen asks you to sign in.", false),
    CODE("This screen asks for a verification code.", true),
    BIOMETRIC("This screen asks for your fingerprint, face or PIN.", true),
    CAPTCHA("This screen has a check that you are a person.", true),
}

/**
 * The rules behind the guardrails switch. They look at what is on the screen, not at what the model
 * says it is doing, so a confused or misled model cannot talk its way past them.
 *
 * The word lists cover English, Arabic, Spanish, French and German. On phones set to another
 * language [languageCovered] is false, and every tap is confirmed instead of guessing.
 */
class Guardrails(private val languageCovered: Boolean = true) {

    fun riskOfTap(screen: Screen, element: Element): Risk? {
        val label = element.label
        if (NEGATIVE.matches(label.trim())) return null
        find(label)?.let { return it }

        if (PERMISSION_APPS.any { it in screen.packageName }) return Risk.ACCOUNT
        if (element.checkable && "settings" in screen.packageName &&
            SECURITY.containsMatchIn("${screen.title} ${screen.allText()}")
        ) return Risk.ACCOUNT

        if (!languageCovered) return Risk.UNKNOWN
        if (label.any { it.isLetter() && !isCoveredScript(it) }) return Risk.UNKNOWN

        // "OK" and "Continue" mean whatever the rest of the screen says, and so does a bare icon.
        val vague = label.isBlank() || GENERIC.matches(label.trim())
        if (!vague) return null
        find(screen.allText())?.let { return it }
        val drafted = screen.elements.any { it.editable && it.value.isNotBlank() && !isSearch(it) }
        return if (label.isBlank() && drafted) Risk.UNKNOWN else null
    }

    /** Pressing Enter sends the message in most chat apps, but is harmless in a search box. */
    fun riskOfEnter(screen: Screen, field: Element): Risk? {
        if (isSearch(field)) return null
        return find(screen.allText()) ?: Risk.SENDING
    }

    private fun isSearch(field: Element) = SEARCH.containsMatchIn(field.label)

    private fun find(text: String): Risk? = when {
        text.isBlank() -> null
        PAYMENT.containsMatchIn(text) -> Risk.PAYMENT
        DELETING.containsMatchIn(text) -> Risk.DELETING
        ACCOUNT.containsMatchIn(text) -> Risk.ACCOUNT
        SENDING.containsMatchIn(text) -> Risk.SENDING
        else -> null
    }

    companion object {
        private val I = setOf(RegexOption.IGNORE_CASE)

        /** Latin words match whole words. Arabic joins prefixes to words, so those match anywhere. */
        private fun words(latin: String, arabic: String) =
            Regex("(?<![\\p{L}\\p{N}])(?:$latin)(?![\\p{L}\\p{N}])|$arabic", I)

        private val PAYMENT = words(
            "pay(?: now)?|payment|buy|purchase|place (?:your )?order|order now|checkout|check out|subscribe|subscription|" +
                "cancel (?:plan|membership)|renew|upgrade|transfer|send money|donate|tip|top up|bid|withdraw|deposit|invest|sell|" +
                "book(?: now| it)?|confirm (?:booking|order)|reserve|" +
                "pagar|comprar|compra|suscribirse|transferir|donar|reservar|realizar pedido|" +
                "payer|acheter|commander|s'abonner|virement|réserver|faire un don|" +
                "bezahlen|zahlen|kaufen|jetzt kaufen|bestellen|abonnieren|überweisen|buchen|spenden",
            "ادفع|دفع|شراء|اشتر|تحويل|اشتراك|اشترك|احجز|حجز|تبرع|إتمام الطلب",
        )
        private val SENDING = words(
            "send|post|publish|tweet|reply|share|forward|comment|submit|call|upload|" +
                "enviar|publicar|responder|compartir|llamar|" +
                "envoyer|publier|répondre|partager|appeler|" +
                "senden|posten|veröffentlichen|antworten|teilen|anrufen",
            "إرسال|ارسال|أرسل|نشر|انشر|رد|مشاركة|اتصال",
        )
        private val DELETING = words(
            "delete|remove|erase|wipe|uninstall|discard|trash|empty (?:trash|bin)|factory reset|reset|" +
                "clear (?:all|data|cache|storage|history|chat)|move to (?:trash|bin)|format|" +
                "eliminar|borrar|quitar|desinstalar|restablecer|" +
                "supprimer|effacer|désinstaller|réinitialiser|" +
                "löschen|entfernen|deinstallieren|zurücksetzen",
            "حذف|احذف|مسح|إزالة|إلغاء التثبيت|إعادة ضبط",
        )
        private val ACCOUNT = words(
            "(?:change|update|save|new|reset|create) password|allow|grant|authori[sz]e|approve|trust|install|" +
                "turn (?:on|off)|enable|disable|deactivate|activate|sign out|log ?out|" +
                "(?:remove|add) account|close account|" +
                "permitir|autorizar|desactivar|activar|cerrar sesión|cambiar contraseña|instalar|" +
                "autoriser|désactiver|activer|se déconnecter|changer le mot de passe|installer|" +
                "zulassen|erlauben|deaktivieren|aktivieren|abmelden|passwort ändern|installieren",
            "سماح|السماح|تفعيل|تعطيل|إيقاف|تسجيل الخروج|تغيير كلمة|تثبيت",
        )
        private val GENERIC = Regex(
            "ok(?:ay)?|yes|confirm|continue|next|done|proceed|agree|i agree|accept|finish|save|apply|go|" +
                "aceptar|sí|confirmar|continuar|siguiente|listo|guardar|" +
                "oui|confirmer|continuer|suivant|accepter|terminer|enregistrer|" +
                "ja|bestätigen|weiter|fertig|akzeptieren|speichern|" +
                "موافق|نعم|تأكيد|متابعة|استمرار|التالي|تم|حفظ|قبول", I,
        )
        private val NEGATIVE = Regex(
            "(?:don.t allow|deny|cancel|no|not now|back|navigate up|no permitir|cancelar|refuser|ne pas autoriser|annuler|" +
                "nicht zulassen|ablehnen|abbrechen|عدم السماح|رفض|إلغاء)", I,
        )
        private val SECURITY = words(
            "security|privacy|permissions?|password|passcode|screen lock|accessibility|device admin|unknown apps|" +
                "find my device|play protect|biometrics?|fingerprint|" +
                "seguridad|privacidad|permisos|contraseña|sécurité|confidentialité|autorisations|mot de passe|" +
                "sicherheit|datenschutz|berechtigungen|passwort",
            "الأمان|الخصوصية|الأذونات|كلمة المرور|كلمة السر",
        )
        private val SEARCH = words("search|find|buscar|rechercher|recherche|suche|suchen|url|address bar|web address", "بحث|ابحث")
        private val PERMISSION_APPS = listOf("permissioncontroller", "packageinstaller")

        private fun isCoveredScript(c: Char) = when (Character.UnicodeScript.of(c.code)) {
            Character.UnicodeScript.LATIN, Character.UnicodeScript.ARABIC -> true
            else -> false
        }

        private val CAPTCHA = Regex("captcha|i.?m not a robot|are you (?:a )?human|verify you are human|select all (?:images|squares)|no soy un robot|je ne suis pas un robot|ich bin kein roboter|لست روبوت", I)
        private val BIOMETRIC = Regex("(?:touch|use|scan|confirm|verify)[^.\\n]{0,30}(?:fingerprint|face ?id|face unlock|biometric)|enter (?:your )?(?:device |screen lock )?pin\\b|بصمة|huella|empreinte|fingerabdruck", I)
        private val CODE = Regex("(?:verification|security|authentication|one.?time|login|confirmation|6.?digit|2fa|sms) (?:code|password|passcode)|\\botp\\b|two.?(?:factor|step)|authenticator app|código de verificación|code de vérification|bestätigungscode|رمز التحقق|رمز التأكيد", I)
        private val SIGN_IN = Regex("sign ?in|log ?in|iniciar sesión|se connecter|anmelden|تسجيل الدخول", I)

        /** Looks for a step that only the user can do. */
        fun gateOn(screen: Screen): Gate? {
            val text = screen.allText()
            val hasField = screen.elements.any { it.editable }
            return when {
                CAPTCHA.containsMatchIn(text) -> Gate.CAPTCHA
                // A page that only mentions codes or fingerprints, such as a help article, is no gate.
                (screen.isPopup || hasField || screen.elements.size <= 12) && BIOMETRIC.containsMatchIn(text) -> Gate.BIOMETRIC
                hasField && CODE.containsMatchIn(text) -> Gate.CODE
                screen.elements.any { it.password } -> Gate.LOGIN
                hasField && screen.elements.any { it.clickable && SIGN_IN.containsMatchIn(it.label) } -> Gate.LOGIN
                else -> null
            }
        }

        /** True for messages that carry a one-time code. */
        fun carriesCode(text: String) = Regex("\\d{4,8}").containsMatchIn(text) && CODE.containsMatchIn(text)

        val COVERED_LANGUAGES = setOf("en", "ar", "es", "fr", "de")
    }
}
