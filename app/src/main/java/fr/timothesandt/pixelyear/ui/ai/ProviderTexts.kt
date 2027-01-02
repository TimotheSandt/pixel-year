package fr.timothesandt.pixelyear.ui.ai

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import fr.timothesandt.pixelyear.R
import fr.timothesandt.pixelyear.online.Connection
import fr.timothesandt.pixelyear.online.Missing
import fr.timothesandt.pixelyear.online.Price
import fr.timothesandt.pixelyear.online.Provider
import fr.timothesandt.pixelyear.online.Spent
import fr.timothesandt.pixelyear.report.AiFailed
import fr.timothesandt.pixelyear.report.AiFailure
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.ceil

/** De qui il s'agit, en deux ou trois mots. */
@get:StringRes
val Provider.maker: Int
    get() = when (this) {
        Provider.CLAUDE -> R.string.provider_claude
        Provider.GEMINI -> R.string.provider_gemini
        Provider.OPENAI -> R.string.provider_openai
        Provider.MISTRAL -> R.string.provider_mistral
        Provider.OPENROUTER -> R.string.provider_openrouter
        Provider.OLLAMA -> R.string.provider_ollama
        Provider.OTHER -> R.string.provider_other
    }

/** Ce qu'il faut savoir avant de s'en servir. */
@get:StringRes
val Provider.tip: Int
    get() = when (this) {
        Provider.CLAUDE -> R.string.provider_claude_tip
        Provider.GEMINI -> R.string.provider_gemini_tip
        Provider.OPENAI -> R.string.provider_openai_tip
        Provider.MISTRAL -> R.string.provider_mistral_tip
        Provider.OPENROUTER -> R.string.provider_openrouter_tip
        Provider.OLLAMA -> R.string.provider_ollama_tip
        Provider.OTHER -> R.string.provider_other_tip
    }

/** Ce que le service fait du texte, à lire avant « Envoyer ». */
@get:StringRes
val Provider.kept: Int
    get() = when (this) {
        Provider.CLAUDE -> R.string.report_online_kept_claude
        Provider.OPENAI -> R.string.report_online_kept_openai
        Provider.GEMINI -> R.string.provider_gemini_tip
        Provider.MISTRAL -> R.string.provider_mistral_tip
        Provider.OPENROUTER -> R.string.report_online_kept_openrouter
        Provider.OLLAMA, Provider.OTHER -> R.string.report_online_kept_unknown
    }

@Composable
fun providerTitle(provider: Provider): String = provider.title ?: stringResource(R.string.provider_other_title)

/** « Prête », ou ce qui manque. */
@Composable
fun connectionStatus(connection: Connection): String = when (connection.missing.firstOrNull()) {
    null -> stringResource(R.string.ais_ready)
    Missing.ADDRESS -> stringResource(R.string.ais_needs_address)
    Missing.KEY -> stringResource(R.string.ais_needs_key)
    Missing.MODEL -> stringResource(R.string.ais_needs_model)
}

/** « 0,03 $ », à la française même sur un téléphone en anglais, comme le reste de l'app. */
fun dollars(amount: Double): String = when {
    amount == 0.0 -> "0 $"
    amount < 0.01 -> "moins de 0,01 $"
    else -> String.format(Locale.FRENCH, "%.2f $", amount)
}

/** Un plafond, arrondi au centime au-dessus : « au plus 0,01 $ » se lit mieux que « au plus moins de 0,01 $ ». */
fun ceiling(amount: Double): String = if (amount == 0.0) "0 $" else String.format(Locale.FRENCH, "%.2f $", ceil(amount * 100) / 100)

/** Un prix par million, sans zéro inutile : « 4 $ », « 0,15 $ ». */
fun rate(amount: Double): String = "${plainRate(amount)} $"

fun plainRate(amount: Double): String = BigDecimal.valueOf(amount).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')

@Composable
fun priceText(price: Price?): String =
    if (price == null) stringResource(R.string.price_unknown) else stringResource(R.string.price_both, rate(price.read), rate(price.written))

/** Ce que la demande a compté. Nul si le service ne l'a pas dit. */
@Composable
fun spentText(spent: Spent?): String {
    if (spent == null) return stringResource(R.string.spent_unsaid)
    val cost = spent.dollars
    val said = when {
        cost == null -> stringResource(R.string.spent_unknown, "${spent.read}", "${spent.written}")
        spent.atLeast -> stringResource(R.string.spent_at_least, dollars(cost), "${spent.read}", "${spent.written}")
        spent.partial -> stringResource(R.string.spent_least, dollars(cost), "${spent.read}", "${spent.written}")
        else -> stringResource(R.string.spent, dollars(cost), "${spent.read}", "${spent.written}")
    }
    return said + (if (spent.partial) " " + stringResource(R.string.spent_partial) else "") + if (spent.unread) " " + stringResource(R.string.spent_unread) else ""
}

/** [service] : le nom du service qui a échoué. */
@Composable
fun failureText(failed: AiFailed, service: String = ""): String =
    stringResource(failed.why.message, service) + failed.status?.let { " " + stringResource(R.string.report_online_code, it) }.orEmpty()

private val AiFailure.message: Int
    get() = when (this) {
        AiFailure.NO_KEY -> R.string.online_error_no_key
        AiFailure.VAULT -> R.string.online_error_vault
        AiFailure.KEY_REFUSED -> R.string.online_error_key
        AiFailure.NO_CREDIT -> R.string.online_error_credit
        AiFailure.TOO_MANY -> R.string.online_error_many
        AiFailure.UNKNOWN_MODEL -> R.string.online_error_model
        AiFailure.TOO_LONG -> R.string.online_error_long
        AiFailure.NO_TRACE -> R.string.online_error_trace
        AiFailure.REJECTED -> R.string.online_error_rejected
        AiFailure.SERVICE_DOWN -> R.string.online_error_down
        AiFailure.NO_NETWORK -> R.string.online_error_network
        AiFailure.TIMEOUT -> R.string.online_error_timeout
        AiFailure.NOT_SECURE -> R.string.online_error_secure
        AiFailure.INTERRUPTED -> R.string.online_error_interrupted
        AiFailure.NO_LIST -> R.string.online_error_no_list
        AiFailure.CUT -> R.string.online_error_cut
        AiFailure.DECLINED -> R.string.online_error_declined
        AiFailure.UNREADABLE -> R.string.online_error_unreadable
        AiFailure.ECHO -> R.string.online_error_echo
        AiFailure.TOO_LITTLE -> R.string.report_phone_little
        AiFailure.NOTHING_SURE -> R.string.report_phone_nothing
        AiFailure.NO_SCHEMA -> R.string.online_error_no_schema
        AiFailure.UNUSABLE -> R.string.online_error_unusable
        AiFailure.BROKEN -> R.string.report_phone_broken
    }
