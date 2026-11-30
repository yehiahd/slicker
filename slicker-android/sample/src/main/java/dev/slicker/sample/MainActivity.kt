package dev.slicker.sample

import android.app.Activity
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.slicker.Slicker
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val http = OkHttpClient.Builder().addInterceptor(Slicker.networkInterceptor()).build()
    private var counter = 0
    private var socket: WebSocket? = null

    /**
     * Test hook: started with an int extra "block_ms" (from Deep Links' "Send an intent", or
     * `adb shell am start -n dev.slicker.sample/.MainActivity --ei block_ms 1000`), the main thread
     * sleeps that long so Performance shows a main-thread block.
     */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        val ms = intent.getIntExtra("block_ms", 0)
        if (ms > 0) {
            android.util.Log.d("SlickerSample", "Blocking the main thread for $ms ms")
            window.decorView.post { Thread.sleep(ms.toLong()) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        seed()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
        }
        val baseUrl = Slicker.environment(
            "API",
            default = "https://httpbin.org",
            options = mapOf("Production" to "https://httpbin.org", "Staging" to "https://staging.httpbin.org"),
            description = "Base URL for every request",
        )
        val payments = Slicker.environment("Payments", default = "sandbox", options = mapOf("Sandbox" to "sandbox", "Live" to "live"))
        layout.addView(TextView(this).apply {
            setPadding(32, 24, 32, 0); textSize = 16f
            text = "API: $baseUrl\nPayments: $payments"
        })
        val flagsView = TextView(this).apply { setPadding(32, 24, 32, 24); textSize = 16f }
        fun showFlags() {
            val newCheckout = Slicker.flag("new_checkout", false)
            val welcome = Slicker.flag("welcome_message", "Hello!")
            val maxItems = Slicker.flag("max_cart_items", 10)
            flagsView.text = "Checkout: ${if (newCheckout) "new" else "old"}\n" +
                "Welcome message: $welcome\nMax cart items: $maxItems"
        }
        showFlags()
        Slicker.onFlagChanged { showFlags() }
        layout.addView(flagsView)
        layout.addView(button("GET request") { call(Request.Builder().url("https://httpbin.org/get").build()) })
        layout.addView(button("POST request") {
            val body = """{"hello":"slicker"}""".toRequestBody("application/json".toMediaType())
            call(Request.Builder().url("https://httpbin.org/post").post(body).build())
        })
        layout.addView(button("GET user (try mocking it)") {
            call(Request.Builder().url("https://httpbin.org/anything/user/42").build())
        })
        layout.addView(button("Track: add to cart") {
            Slicker.logEvent(
                "add_to_cart",
                mapOf("item_id" to "sku_1093", "price" to 12.5, "quantity" to ++counter, "tags" to listOf("sale", "new")),
                source = "Firebase",
            )
        })
        layout.addView(button("Track: screen view") {
            Slicker.logEvent("screen_view", Bundle().apply { putString("screen_name", "Home"); putLong("load_ms", 184) }, "Amplitude")
        })
        val socketView = TextView(this).apply { setPadding(32, 8, 32, 8); text = "WebSocket: not connected" }
        fun showSocket(text: String) = runOnUiThread { socketView.text = "WebSocket: $text" }
        layout.addView(socketView)
        layout.addView(button("Open WebSocket") {
            socket?.cancel()
            showSocket("connecting…")
            // Public echo server: sends back every message it receives.
            val request = Request.Builder().url("wss://ws.postman-echo.com/raw").build()
            socket = Slicker.webSocketFactory(http).newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    showSocket("open")
                    webSocket.send("""{"type":"hello","client":"slicker-sample"}""")
                }

                override fun onMessage(webSocket: WebSocket, text: String) = showSocket("open, last echo: $text")

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (socket === webSocket) socket = null
                    showSocket("closed ($code $reason)")
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (socket === webSocket) socket = null
                    showSocket("failed: ${t.javaClass.simpleName}")
                }
            })
        })
        layout.addView(button("Send WebSocket message") {
            val current = socket
            if (current == null) {
                Toast.makeText(this, "Open the WebSocket first", Toast.LENGTH_SHORT).show()
            } else {
                current.send("""{"type":"ping","count":${++counter},"items":["a","b"]}""")
            }
        })
        layout.addView(button("Close WebSocket") {
            val current = socket
            if (current == null) {
                Toast.makeText(this, "No open WebSocket", Toast.LENGTH_SHORT).show()
            } else {
                showSocket("closing…")
                current.close(1000, "Done")
            }
        })
        layout.addView(button("Leak this screen") {
            // Deliberate leak for the LeakCanary plugin: keeps this activity alive after it closes.
            leaked += this
            recreate()
        })
        layout.addView(button("Change a preference") {
            getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putInt("counter", ++counter).apply()
        })
        layout.addView(button("Block main thread (1 s)") { Thread.sleep(1000) })
        layout.addView(button("Freeze main thread (20 s, tap again for an ANR)") { Thread.sleep(20_000) })
        layout.addView(button("Read a file on the main thread") {
            java.io.File(filesDir, "strict.txt").apply { writeText("hello") }.readText()
        })
        layout.addView(button("Show order notification") {
            if (android.os.Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
            } else {
                SampleNotifications.show(this, "Order 1093 is on its way", "Arriving in 20 minutes", mapOf("order_id" to "1093"))
            }
        })
        layout.addView(button("Simulate a push") {
            val data = mapOf("type" to "order", "order_id" to "1094", "status" to "Delivered")
            Slicker.logPush(data, title = "Order 1094 delivered", body = "Enjoy your coffee!", source = "FCM")
            SampleNotifications.show(this, "Order 1094 delivered", "Enjoy your coffee!", data)
        })
        layout.addView(button("Open Compose screen") {
            startActivity(android.content.Intent(this, ComposeActivity::class.java))
        })
        setContentView(android.widget.ScrollView(this).apply { addView(layout) })
        registerActions()
        registerScreenButtonsAsActions(layout)
    }

    /** Lets the desktop press the sample screen's demo buttons too, from the Actions plugin. */
    private fun registerScreenButtonsAsActions(layout: LinearLayout) {
        val groups = mapOf(
            "POST request" to "Network",
            "GET user (try mocking it)" to "Network",
            "Track: add to cart" to "Analytics",
            "Track: screen view" to "Analytics",
            "Open WebSocket" to "WebSocket",
            "Send WebSocket message" to "WebSocket",
            "Close WebSocket" to "WebSocket",
            "Change a preference" to "Storage",
            "Show order notification" to "Notifications",
            "Simulate a push" to "Notifications",
            "Leak this screen" to "Debug",
            "Read a file on the main thread" to "Debug",
            "Open Compose screen" to "Screens",
        )
        for (i in 0 until layout.childCount) {
            val view = layout.getChildAt(i) as? android.widget.Button ?: continue
            val name = view.text.toString()
            val group = groups[name] ?: continue
            Slicker.addAction(name, group = group) { view.performClick() }
        }
    }

    private fun registerActions() {
        Slicker.addAction("GET request", group = "Network") {
            call(Request.Builder().url("https://httpbin.org/get").build())
        }
        Slicker.addAction("Download 100 KB", group = "Network", description = "Reads the whole body and logs how long it took") {
            thread {
                val start = System.currentTimeMillis()
                val result = runCatching {
                    http.newCall(Request.Builder().url("https://httpbin.org/bytes/102400").build()).execute()
                        .use { "${it.code}, ${it.body?.bytes()?.size ?: 0} bytes" }
                }
                android.util.Log.i("SlickerSample", "Download: ${result.getOrElse { it.toString() }} in ${System.currentTimeMillis() - start} ms")
            }
        }
        Slicker.addAction("Log out", group = "Account", description = "Clears the saved session") {
            getSharedPreferences("session", Context.MODE_PRIVATE).edit().clear().apply()
            Toast.makeText(this, "Logged out", Toast.LENGTH_SHORT).show()
        }
        Slicker.addAction("Switch to staging", group = "Environment") {
            getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("environment", "staging").apply()
            Toast.makeText(this, "Using staging", Toast.LENGTH_SHORT).show()
        }
        Slicker.addAction("Switch to production", group = "Environment") {
            getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString("environment", "production").apply()
            Toast.makeText(this, "Using production", Toast.LENGTH_SHORT).show()
        }
        val settings = getSharedPreferences("settings", Context.MODE_PRIVATE)
        Slicker.addAction(
            "Set base URL",
            group = "Environment",
            description = "Saved as base_url in the settings preferences",
            input = settings.getString("base_url", "https://api.example.com/")!!,
        ) { url ->
            settings.edit().putString("base_url", url).apply()
            Toast.makeText(this, "Base URL: $url", Toast.LENGTH_SHORT).show()
        }
        Slicker.addAction("Clear cache", group = "Storage", description = "Deletes the app's cache folder") {
            cacheDir.deleteRecursively()
            Toast.makeText(this, "Cache cleared", Toast.LENGTH_SHORT).show()
        }
        Slicker.addAction("Block main thread (1 s)", group = "Debug", description = "For the Performance plugin") {
            Thread.sleep(1000)
        }
        Slicker.addAction("Crash the app", group = "Debug", description = "Throws an exception, for the Crash Reporter") {
            // Actions catch exceptions from the action itself, so crash on the next main-loop turn.
            window.decorView.post { throw IllegalStateException("Sample crash from the Actions plugin") }
        }
    }

    private fun button(text: String, onClick: () -> Unit) =
        Button(this).apply { this.text = text; setOnClickListener { onClick() } }

    private fun call(request: Request) = thread { runCatching { http.newCall(request).execute().close() } }

    private fun seed() {
        getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putString("username", "driver42").putBoolean("darkMode", true)
            .putInt("counter", 0).putStringSet("tags", setOf("a", "b")).apply()
        getSharedPreferences("session", Context.MODE_PRIVATE).edit().putLong("loginAt", System.currentTimeMillis()).apply()
        object : SQLiteOpenHelper(this, "sample.db", null, 1) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE rides (id INTEGER PRIMARY KEY, rider TEXT, fare REAL, done INTEGER)")
                db.execSQL("CREATE INDEX idx_rider ON rides(rider)")
                repeat(25) { db.execSQL("INSERT INTO rides(rider, fare, done) VALUES ('rider$it', ${it * 1.5}, ${it % 2})") }
            }
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }.writableDatabase.close()
    }

    companion object {
        private val leaked = mutableListOf<Any>()
    }
}
