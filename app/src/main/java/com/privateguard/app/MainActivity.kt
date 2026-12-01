package com.privateguard.app

import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private val bg = Color(0xFF0E121B)
private val surface = Color(0xFF192232)
private val accent = Color(0xFF22B79D)
data class Account(val name: String, val secret: String)

private fun key(password: String, salt: ByteArray): SecretKeySpec {
    val spec = PBEKeySpec(password.toCharArray(), salt, 210_000, 256)
    val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    spec.clearPassword()
    return SecretKeySpec(bytes, "AES")
}
private fun encrypt(password: String, plaintext: String): String {
    val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
    val nonce = ByteArray(12).also { SecureRandom().nextBytes(it) }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, nonce))
    return Base64.encodeToString(salt + nonce + cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
}
private fun decrypt(password: String, payload: String): String {
    val data = Base64.decode(payload, Base64.DEFAULT)
    require(data.size >= 45) { "Cofre inválido" }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, key(password, data.copyOfRange(0,16)), GCMParameterSpec(128, data.copyOfRange(16,28)))
    return String(cipher.doFinal(data.copyOfRange(28,data.size)), Charsets.UTF_8)
}
private fun validateSecret(secret: String): String {
    val clean = secret.trim()
    val decoded = Base64.decode(clean, Base64.DEFAULT)
    require(decoded.size == 20 && clean.matches(Regex("[A-Za-z0-9+/]+={0,2}"))) {
        "shared_secret Base64 inválido (20 bytes esperados)"
    }
    return clean
}
private fun steamCode(secret: String, time: Long): String {
    val keyBytes = Base64.decode(secret, Base64.DEFAULT)
    val msg = java.nio.ByteBuffer.allocate(8).putLong(time / 30).array()
    val mac = Mac.getInstance("HmacSHA1")
    mac.init(SecretKeySpec(keyBytes, "HmacSHA1"))
    val hash = mac.doFinal(msg)
    val offset = hash.last().toInt() and 15
    var n = ((hash[offset].toInt() and 127) shl 24) or
        ((hash[offset+1].toInt() and 255) shl 16) or
        ((hash[offset+2].toInt() and 255) shl 8) or
        (hash[offset+3].toInt() and 255)
    val alphabet = "23456789BCDFGHJKMNPQRTVWXY"
    return buildString {
        repeat(5) {
            append(alphabet[n % alphabet.length])
            n /= alphabet.length
        }
    }
}
private fun toJson(accounts: List<Account>): String = JSONArray().apply {
    accounts.forEach {
        put(JSONObject().put("name",it.name).put("secret",it.secret))
    }
}.toString()
private fun fromJson(data: String): List<Account> {
    val arr = JSONArray(data)
    return (0 until arr.length()).map { i ->
        val item=arr.getJSONObject(i)
        Account(item.getString("name"), validateSecret(item.getString("secret")))
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("vault", MODE_PRIVATE)
        setContent {
            var password by remember { mutableStateOf("") }
            var unlocked by remember { mutableStateOf(false) }
            var accounts by remember { mutableStateOf(listOf<Account>()) }
            var name by remember { mutableStateOf("") }
            var secret by remember { mutableStateOf("") }
            var query by remember { mutableStateOf("") }
            var message by remember { mutableStateOf("") }
            var seconds by remember { mutableLongStateOf(System.currentTimeMillis()/1000) }
            LaunchedEffect(unlocked) {
                while(unlocked) {
                    seconds=System.currentTimeMillis()/1000
                    delay(1000)
                }
            }
            fun save(updated: List<Account>) {
                prefs.edit().putString("data", encrypt(password, toJson(updated))).apply()
                accounts = updated
            }
            val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if(uri != null) try {
                    val raw = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                    val obj = JSONObject(raw)
                    val imported = Account(
                        obj.optString("account_name", obj.optString("steamid", "Conta importada")),
                        validateSecret(obj.getString("shared_secret"))
                    )
                    save(accounts.filterNot { it.name == imported.name } + imported)
                    message = "Conta importada"
                } catch(e: Exception) {
                    message = "Falha ao importar: ${e.message}"
                }
            }
            val backupLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.CreateDocument("application/octet-stream")
            ) { uri ->
                if(uri != null) try {
                    contentResolver.openOutputStream(uri)?.use {
                        it.write(encrypt(password,toJson(accounts)).toByteArray())
                    }
                    message="Backup exportado"
                } catch(e: Exception) {
                    message="Falha no backup: ${e.message}"
                }
            }
            val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                if(uri != null) try {
                    val raw = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                    val restored = fromJson(decrypt(password,raw.trim()))
                    save(restored)
                    message="Backup restaurado (${restored.size} contas)"
                } catch(e: Exception) {
                    message="Falha na restauração: senha ou arquivo inválido"
                }
            }
            MaterialTheme(colorScheme=darkColorScheme(primary=accent, background=bg, surface=surface, onSurface=Color.White)) {
                Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text("STEAM GUARD MANAGER", style=MaterialTheme.typography.headlineSmall, color=accent)
                    if(!unlocked) {
                        Text(if(prefs.contains("data")) "Desbloquear cofre" else "Criar senha mestra")
                        OutlinedTextField(
                            password, {password=it},
                            label={Text("Senha mestra")},
                            visualTransformation=PasswordVisualTransformation(),
                            modifier=Modifier.fillMaxWidth()
                        )
                        Button(onClick={
                            try {
                                require(password.length>=8) { "Use pelo menos 8 caracteres" }
                                val data=prefs.getString("data",null)
                                if(data == null) {
                                    save(emptyList())
                                } else {
                                    accounts=fromJson(decrypt(password,data))
                                }
                                unlocked=true
                                message=""
                            } catch(e:Exception) {
                                message="Senha incorreta ou cofre inválido"
                            }
                        },modifier=Modifier.fillMaxWidth()) {
                            Text(if(prefs.contains("data")) "Desbloquear" else "Criar cofre")
                        }
                    } else {
                        OutlinedTextField(query,{query=it},label={Text("Pesquisar contas")},modifier=Modifier.fillMaxWidth())
                        Text("Códigos renovam em ${30-seconds%30}s")
                        LazyColumn(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            items(accounts.filter { it.name.contains(query,true) }) { acc ->
                                Card(
                                    colors=CardDefaults.cardColors(containerColor=surface),
                                    shape=RoundedCornerShape(14.dp),
                                    modifier=Modifier.fillMaxWidth()
                                ) {
                                    Column(Modifier.padding(14.dp)) {
                                        Text(acc.name)
                                        Text(steamCode(acc.secret,seconds),style=MaterialTheme.typography.headlineMedium,color=accent)
                                        TextButton(onClick={save(accounts.filterNot { it.name==acc.name })}) {
                                            Text("Remover conta")
                                        }
                                    }
                                }
                            }
                        }
                        OutlinedTextField(name,{name=it},label={Text("Nome da conta")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        OutlinedTextField(secret,{secret=it},label={Text("shared_secret (Base64)")},modifier=Modifier.fillMaxWidth(),singleLine=true)
                        Button(onClick={
                            try {
                                require(name.isNotBlank())
                                val value=validateSecret(secret)
                                save(accounts.filterNot{it.name==name}+Account(name.trim(),value))
                                name=""
                                secret=""
                                message="Conta adicionada"
                            }catch(e:Exception){
                                message="Nome ou shared_secret inválido"
                            }
                        },modifier=Modifier.fillMaxWidth()) {
                            Text("Adicionar manualmente")
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick={importLauncher.launch("*/*")}) { Text("Importar .maFile") }
                            OutlinedButton(onClick={backupLauncher.launch("steamguard-backup.enc")}) { Text("Backup") }
                            OutlinedButton(onClick={restoreLauncher.launch("*/*")}) { Text("Restaurar") }
                        }
                        Text(
                            "Confirmações Steam e login nativo: ainda não disponíveis nesta versão Android.",
                            style=MaterialTheme.typography.bodySmall
                        )
                    }
                    if(message.isNotBlank()) {
                        Text(message,color=Color(0xFFFFC078),style=MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
