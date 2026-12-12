package eu.kanade.tachiyomi.ui.browse.extension

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.extension.ExtensionManager
import tachiyomi.i18n.kmk.KMR
import tachiyomi.presentation.core.components.material.Scaffold
import tachiyomi.presentation.core.i18n.stringResource
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

// KMK -->
class ExtensionOrderScreen : Screen() {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val preferences = Injekt.get<SourcePreferences>()
        val manager = Injekt.get<ExtensionManager>()
        val extensions by manager.installedExtensionsFlow.collectAsState()
        val saved by preferences.extensionOrder.changes().collectAsState(initial = preferences.extensionOrder.get())
        val byPackage = extensions.associateBy { it.pkgName }
        val alphabetic = extensions.sortedBy { it.name.lowercase() }.map { it.pkgName }
        val order = orderedExtensionPackages(saved, alphabetic)

        fun move(from: Int, to: Int) {
            val reordered = moveExtensionPackage(order, from, to)
            val missing = saved.filterNot { it in byPackage }
            preferences.extensionOrder.set(reordered + missing)
        }

        Scaffold(
            topBar = { scrollBehavior ->
                AppBar(
                    title = stringResource(KMR.strings.mekuri_extension_order),
                    navigateUp = navigator::pop,
                    scrollBehavior = scrollBehavior,
                )
            },
        ) { contentPadding ->
            LazyColumn(contentPadding = contentPadding) {
                item {
                    Text(
                        text = stringResource(KMR.strings.mekuri_extension_order_description),
                        modifier = Modifier.padding(16.dp),
                    )
                }
                itemsIndexed(order, key = { _, pkg -> pkg }) { index, pkg ->
                    val extension = byPackage[pkg] ?: return@itemsIndexed
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = extension.name, modifier = Modifier.weight(1f))
                        IconButton(onClick = { move(index, index - 1) }, enabled = index > 0) {
                            Icon(Icons.Outlined.ArrowUpward, stringResource(KMR.strings.mekuri_move_up))
                        }
                        IconButton(onClick = { move(index, index + 1) }, enabled = index < order.lastIndex) {
                            Icon(Icons.Outlined.ArrowDownward, stringResource(KMR.strings.mekuri_move_down))
                        }
                    }
                }
            }
        }
    }
}
// KMK <--
