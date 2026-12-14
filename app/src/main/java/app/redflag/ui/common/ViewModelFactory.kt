package app.redflag.ui.common

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.redflag.AppContainer
import app.redflag.container

/**
 * Crée le ViewModel d'un écran en lui passant ses dépendances (le conteneur, le contexte de l'app, les arguments de l'intent)
 * plutôt que de le laisser aller les chercher : un test peut ainsi construire le même ViewModel avec une base de données de test.
 *
 * Le contexte passé est celui de l'app, mais avec la configuration de l'écran : quand le processus a été lancé par le service
 * d'accessibilité, le contexte de l'Application garde la langue du système et ignore celle choisie pour l'app (Android 13+),
 * si bien que les libellés traduits par le ViewModel (enjeu le plus présent, explication d'un enjeu) sortaient en anglais.
 * Le contexte de l'app (et non l'activité) évite de garder l'écran en mémoire au-delà de sa vie.
 */
inline fun <reified VM : ViewModel> ComponentActivity.screenViewModel(
    crossinline create: (container: AppContainer, context: Context, handle: SavedStateHandle) -> VM,
) = viewModels<VM> {
    viewModelFactory {
        initializer { create(container, screenLocaleContext(), createSavedStateHandle()) }
    }
}

/** Le contexte de l'app dans la langue de cet écran (voir [screenViewModel]). */
fun ComponentActivity.screenLocaleContext(): Context = applicationContext.createConfigurationContext(resources.configuration)
