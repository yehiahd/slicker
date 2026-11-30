package dev.slicker.sample

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** A small Compose screen for trying the Layout Inspector. */
class ComposeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { CartScreen() } }
    }
}

@Composable
fun CartScreen() {
    var quantity by remember { mutableIntStateOf(1) }
    Column(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Your cart", style = MaterialTheme.typography.headlineMedium)
        CartItem(name = "Coffee beans", price = 12.5, quantity = quantity)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { quantity-- }, enabled = quantity > 1) { Text("Remove one") }
            Button(onClick = { quantity++ }, modifier = Modifier.testTag("add")) { Text("Add one") }
        }
    }
}

@Composable
fun CartItem(name: String, price: Double, quantity: Int) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Spacer(Modifier.size(40.dp).background(Color(0xFF8D6E63), RoundedCornerShape(8.dp)))
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                Text("$quantity × $$price")
            }
        }
    }
}
