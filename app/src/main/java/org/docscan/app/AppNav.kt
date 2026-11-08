package org.docscan.app

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController

@Composable
fun AppNav(vm: DocsViewModel) {
    val nav = rememberNavController()
    NavHost(nav, "list") {
        composable("list") {
            ListScreen(vm, { nav.navigate("doc/$it") }, { nav.navigate("doc/$it"); nav.navigate("camera/$it") }, { nav.navigate("trash") })
        }
        composable("trash") { TrashScreen(vm) { nav.popBackStack() } }
        composable("doc/{id}") { e ->
            val id = e.arguments!!.getString("id")!!
            DocScreen(vm, id, { nav.navigate("camera/$id") }, { nav.navigate("crop/$id") },
                { nav.navigate("sign/$id/$it") }, { nav.navigate("signature") }) { nav.popBackStack() }
        }
        composable("camera/{id}") { e ->
            val id = e.arguments!!.getString("id")!!
            CameraScreen(vm, id, { nav.popBackStack() }) { nav.navigate("crop/$id") }
        }
        composable("signature") { SignatureScreen(vm) { nav.popBackStack() } }
        composable("sign/{id}/{page}") { e ->
            SignPageScreen(vm, e.arguments!!.getString("id")!!, e.arguments!!.getString("page")!!, { nav.navigate("signature") }) { nav.popBackStack() }
        }
        composable("crop/{id}") { CropScreen(vm, it.arguments!!.getString("id")!!) { nav.popBackStack() } }
    }
}
