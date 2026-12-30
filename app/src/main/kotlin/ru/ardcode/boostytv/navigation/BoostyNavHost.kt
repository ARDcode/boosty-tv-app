package ru.ardcode.boostytv.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import ru.ardcode.boostytv.core.model.AuthState
import ru.ardcode.boostytv.core.ui.Motion
import ru.ardcode.boostytv.core.ui.component.LoadingState
import ru.ardcode.boostytv.feature.blog.BlogScreen
import ru.ardcode.boostytv.feature.home.HomeScreen
import ru.ardcode.boostytv.feature.pairing.AuthLandingScreen
import ru.ardcode.boostytv.feature.pairing.QrPairingScreen
import ru.ardcode.boostytv.feature.pairing.PhoneLoginScreen
import ru.ardcode.boostytv.feature.player.PlayerScreen
import ru.ardcode.boostytv.feature.update.UpdatePrompt
import android.net.Uri

object Routes {
    /** Choice of sign-in route. */
    const val AUTH = "auth"
    const val PAIRING_QR = "auth/qr"
    const val PAIRING_PHONE = "auth/phone"
    const val HOME = "home"
    const val BLOG = "blog/{blogUrl}"
    const val PLAYER = "player/{blogUrl}/{postId}"

    fun blog(blogUrl: String) = "blog/${blogUrl.encodeArg()}"
    fun player(blogUrl: String, postId: String) =
        "player/${blogUrl.encodeArg()}/${postId.encodeArg()}"
}

/** Blog slugs are user-controlled and can contain characters that break a route. */
private fun String.encodeArg(): String = Uri.encode(this)

@Composable
fun BoostyNavHost(
    navController: NavHostController = rememberNavController(),
    viewModel: RootViewModel = hiltViewModel(),
) {
    val authState by viewModel.authState.collectAsStateWithLifecycle()
    val signOutState by viewModel.signOutState.collectAsStateWithLifecycle()

    when (authState) {
        AuthState.Unknown -> {
            LoadingState()
            return
        }

        AuthState.SignedOut -> {
            // Bounce back to pairing from wherever the user was when the session
            // died -- a refresh failure mid-session must not leave them on a
            // screen that can only show errors.
            LaunchedEffect(Unit) {
                navController.navigate(Routes.AUTH) {
                    popUpTo(0) { inclusive = true }
                }
            }
        }

        is AuthState.SignedIn -> Unit
    }

    NavHost(
        navController = navController,
        startDestination = if (authState is AuthState.SignedIn) Routes.HOME else Routes.AUTH,
        // The default 700 ms cross-fade draws two full screens at once and
        // leaves the page visible behind the first frames of a video.
        enterTransition = { if (Motion.isReduced) EnterTransition.None else fadeIn(tween(120)) },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
    ) {
        // Both sign-in routes converge here: clear the whole auth
        // subgraph so Back from Home never lands on a sign-in screen for an
        // account that is already signed in.
        val toHome: () -> Unit = {
            navController.navigate(Routes.HOME) {
                popUpTo(Routes.AUTH) { inclusive = true }
            }
        }

        composable(Routes.AUTH) {
            AuthLandingScreen(
                onChoosePhonePairing = { navController.navigate(Routes.PAIRING_QR) },
                onChooseOnDevice = { navController.navigate(Routes.PAIRING_PHONE) },
            )
        }

        composable(Routes.PAIRING_QR) {
            QrPairingScreen(onPaired = toHome, onBack = { navController.popBackStack() })
        }

        composable(Routes.PAIRING_PHONE) {
            PhoneLoginScreen(onSignedIn = toHome, onBack = { navController.popBackStack() })
        }

        composable(Routes.HOME) {
            HomeScreen(
                onSignOut = viewModel::signOut,
                signingOut = signOutState.inProgress,
                signOutError = signOutState.error,
                onVideoClick = { blogUrl, postId -> navController.navigate(Routes.player(blogUrl, postId)) },
                onBlogClick = { blogUrl ->
                    navController.navigate(Routes.blog(blogUrl))
                },
            )
        }

        composable(
            route = Routes.BLOG,
            arguments = listOf(navArgument("blogUrl") { type = NavType.StringType }),
        ) { entry ->
            val blogUrl = entry.arguments?.getString("blogUrl").orEmpty()
            BlogScreen(
                blogUrl = blogUrl,
                onVideoClick = { blog, postId -> navController.navigate(Routes.player(blog, postId)) },
            )
        }

        playerDestination()
    }

    val page by navController.currentBackStackEntryAsState()
    UpdatePrompt(enabled = page?.destination?.route.let { it == Routes.HOME || it == Routes.AUTH })
}

/**
 * The player is a screen of the activity's own window. It used to be a dialog,
 * whose window is sized from the configuration: on boxes that reserve room for
 * system bars it was smaller than the display and the page showed around it.
 * The previous screen restores its scroll position and focus when it returns.
 */
internal fun NavGraphBuilder.playerDestination(
    content: @Composable (String, String) -> Unit = { blog, post ->
        PlayerScreen(blogUrl = blog, postId = post)
    },
) {
    composable(
        route = Routes.PLAYER,
        arguments = listOf(
            navArgument("blogUrl") { type = NavType.StringType },
            navArgument("postId") { type = NavType.StringType },
        ),
        enterTransition = { EnterTransition.None },
    ) { entry ->
        val blogUrl = entry.arguments?.getString("blogUrl").orEmpty()
        val postId = entry.arguments?.getString("postId").orEmpty()
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            content(blogUrl, postId)
        }
    }
}
