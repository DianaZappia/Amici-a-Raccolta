package it.diana.amiciaraccolta.auth

import it.diana.amiciaraccolta.domain.Participant
import it.diana.amiciaraccolta.domain.ParticipantRepository
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import jakarta.servlet.http.HttpSession
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component
import org.springframework.stereotype.Service
import org.springframework.web.servlet.HandlerInterceptor
import java.io.Serializable
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64

@ConfigurationProperties("app.admin")
data class AdminProperties(
    val firstName: String = "Diana",
    val lastName: String = "Zappia",
    val password: String = "",
)

/** The logged-in user, stored in the HTTP session. */
data class CurrentUser(val participantId: Long, val name: String, val admin: Boolean) : Serializable

private const val SESSION_KEY = "currentUser"
const val CURRENT_USER_ATTR = "currentUser"

fun HttpSession.currentUser(): CurrentUser? = getAttribute(SESSION_KEY) as? CurrentUser
fun HttpServletRequest.currentUser(): CurrentUser =
    getAttribute(CURRENT_USER_ATTR) as? CurrentUser ?: throw IllegalStateException("Utente non autenticato")

object Names {
    private val spaces = Regex("\\s+")

    /** "  mario   ROSSI " -> "Mario Rossi" */
    fun display(first: String, last: String): String =
        "${clean(first)} ${clean(last)}".trim().split(' ').joinToString(" ") { capitalizeParts(it) }

    /** Comparison key: lowercase, no accents, no double spaces. "Mària Rossi" == "maria  rossi" */
    fun key(first: String, last: String): String =
        Normalizer.normalize("${clean(first)} ${clean(last)}".trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()

    private fun clean(s: String) = s.trim().replace(spaces, " ")

    // Uppercase after space, apostrophe or hyphen: "d'angelo-bianchi" -> "D'Angelo-Bianchi"
    private fun capitalizeParts(word: String): String {
        val sb = StringBuilder()
        var upperNext = true
        for (c in word.lowercase()) {
            sb.append(if (upperNext) c.uppercaseChar() else c)
            upperNext = c == '\'' || c == '-'
        }
        return sb.toString()
    }
}

sealed interface LoginResult {
    data class Ok(val user: CurrentUser) : LoginResult
    data class Error(val message: String) : LoginResult
    /** The admin's name was entered: a password is required. */
    data object PasswordRequired : LoginResult
}

@Service
class AuthService(
    private val props: AdminProperties,
    private val participants: ParticipantRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val adminKey = Names.key(props.firstName, props.lastName)
    private val adminPassword: String = props.password.ifBlank {
        val generated = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(ByteArray(12).also { SecureRandom().nextBytes(it) })
        log.warn("ADMIN_PASSWORD not set: temporary admin password for this run = {}", generated)
        generated
    }

    fun isAdminName(first: String, last: String) = Names.key(first, last) == adminKey

    fun isAdmin(participant: Participant) = participant.nameKey == adminKey

    fun login(first: String, last: String, password: String?): LoginResult {
        if (first.isBlank() || last.isBlank()) return LoginResult.Error("Inserisci nome e cognome.")
        if (first.length > 60 || last.length > 60) return LoginResult.Error("Nome o cognome troppo lunghi.")

        val key = Names.key(first, last)
        val admin = key == adminKey
        if (admin) {
            if (password.isNullOrEmpty()) return LoginResult.PasswordRequired
            if (!MessageDigest.isEqual(password.toByteArray(), adminPassword.toByteArray())) {
                return LoginResult.Error("Password errata.")
            }
        }
        val participant = findOrCreate(key, Names.display(first, last))
        return LoginResult.Ok(CurrentUser(participant.id!!, participant.displayName, admin))
    }

    private fun findOrCreate(key: String, display: String): Participant =
        participants.findByNameKey(key) ?: try {
            participants.save(Participant(displayName = display, nameKey = key))
        } catch (e: DataIntegrityViolationException) {
            // Two simultaneous logins with the same name
            participants.findByNameKey(key) ?: throw e
        }

    fun storeInSession(session: HttpSession, user: CurrentUser) = session.setAttribute(SESSION_KEY, user)
}

/** Blocks anonymous users; /admin pages require the admin. */
@Component
class AuthInterceptor : HandlerInterceptor {
    override fun preHandle(request: HttpServletRequest, response: HttpServletResponse, handler: Any): Boolean {
        val user = request.getSession(false)?.currentUser()
        val path = request.requestURI.removePrefix(request.contextPath)
        val isApi = path.startsWith("/api/")

        if (user == null) {
            if (isApi) {
                response.sendError(HttpServletResponse.SC_UNAUTHORIZED)
            } else {
                val target = path + (request.queryString?.let { "?$it" } ?: "")
                response.sendRedirect(
                    request.contextPath + "/login?next=" + URLEncoder.encode(target, Charsets.UTF_8)
                )
            }
            return false
        }
        if ((path.startsWith("/admin") || path.startsWith("/api/admin")) && !user.admin) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN)
            return false
        }
        request.setAttribute(CURRENT_USER_ATTR, user)
        return true
    }
}
