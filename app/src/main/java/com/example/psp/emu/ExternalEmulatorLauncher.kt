package com.example.psp.emu

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.psp.fs.PspGameEntry
import com.example.psp.fs.PspGameFormat
import java.io.File

object ExternalEmulatorLauncher {
  private const val PKG_PPSSPP = "org.ppsspp.ppsspp"
  private const val PKG_PPSSPP_GOLD = "org.ppsspp.ppssppgold"
  private const val ACT_PPSSPP = "org.ppsspp.ppsspp.PpssppActivity"

  private const val PKG_DUCKSTATION = "com.github.stenzek.duckstation"
  private const val ACT_DUCKSTATION = "com.github.stenzek.duckstation.EmulationActivity"

  fun isPs1Game(game: PspGameEntry): Boolean =
    game.format == PspGameFormat.PS1_BIN ||
      game.format == PspGameFormat.PS1_PBP ||
      game.format == PspGameFormat.PSX_EXE

  fun installedPpssppPackage(context: Context): String? {
    val pm = context.packageManager
    return listOf(PKG_PPSSPP_GOLD, PKG_PPSSPP).firstOrNull { isPackageInstalled(pm, it) }
  }

  fun isDuckStationInstalled(context: Context): Boolean =
    isPackageInstalled(context.packageManager, PKG_DUCKSTATION)

  fun recommendedLabel(context: Context, game: PspGameEntry): String {
    return if (isPs1Game(game)) {
      if (isDuckStationInstalled(context)) "Play in DuckStation" else "Get DuckStation"
    } else {
      if (installedPpssppPackage(context) != null) "Play in PPSSPP" else "Get PPSSPP"
    }
  }

  fun launchRecommended(context: Context, game: PspGameEntry): String {
    return if (isPs1Game(game)) {
      launchInDuckStation(context, game)
    } else {
      launchInPpsspp(context, game)
    }
  }

  fun launchInPpsspp(context: Context, game: PspGameEntry): String {
    val pkg = installedPpssppPackage(context)
      ?: return openStorePage(context, PKG_PPSSPP, "PPSSPP")

    val dataUri = resolveShareableUri(context, game) ?: return openAppOnly(context, pkg, "PPSSPP")
    return try {
      val intent = Intent(Intent.ACTION_VIEW).apply {
        component = ComponentName(pkg, ACT_PPSSPP)
        setDataAndType(dataUri, "application/octet-stream")
        putExtra("org.ppsspp.ppsspp.Args", "--pause-menu-exit")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.grantUriPermission(pkg, dataUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
      context.startActivity(intent)
      "Launching ${game.title} in PPSSPP"
    } catch (_: Exception) {
      try {
        val fallback = Intent(Intent.ACTION_VIEW).apply {
          `package` = pkg
          data = dataUri
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(fallback)
        "Launching ${game.title} in PPSSPP"
      } catch (_: Exception) {
        openAppOnly(context, pkg, "PPSSPP")
      }
    }
  }

  fun launchInDuckStation(context: Context, game: PspGameEntry): String {
    if (!isDuckStationInstalled(context)) {
      return openStorePage(context, PKG_DUCKSTATION, "DuckStation")
    }
    val dataUri = resolveShareableUri(context, game)
      ?: return openAppOnly(context, PKG_DUCKSTATION, "DuckStation")
    return try {
      val intent = Intent(Intent.ACTION_VIEW).apply {
        component = ComponentName(PKG_DUCKSTATION, ACT_DUCKSTATION)
        setDataAndType(dataUri, "application/octet-stream")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.grantUriPermission(PKG_DUCKSTATION, dataUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
      context.startActivity(intent)
      "Launching ${game.title} in DuckStation"
    } catch (_: Exception) {
      try {
        val fallback = Intent(Intent.ACTION_MAIN).apply {
          component = ComponentName(PKG_DUCKSTATION, ACT_DUCKSTATION)
          putExtra("bootPath", game.filePath)
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(fallback)
        "Launching ${game.title} in DuckStation"
      } catch (_: Exception) {
        openAppOnly(context, PKG_DUCKSTATION, "DuckStation")
      }
    }
  }

  private fun resolveShareableUri(context: Context, game: PspGameEntry): Uri? {
    if (!game.contentUri.isNullOrBlank()) {
      return Uri.parse(game.contentUri)
    }
    val file = File(game.filePath)
    if (!file.exists()) return null
    return try {
      FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    } catch (_: Exception) {
      null
    }
  }

  private fun isPackageInstalled(pm: PackageManager, pkg: String): Boolean =
    try {
      pm.getPackageInfo(pkg, 0)
      true
    } catch (_: Exception) {
      false
    }

  private fun openAppOnly(context: Context, pkg: String, name: String): String {
    return try {
      val launch = context.packageManager.getLaunchIntentForPackage(pkg)
      if (launch != null) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        "Opened $name"
      } else {
        "Unable to launch $name"
      }
    } catch (_: Exception) {
      "Unable to launch $name"
    }
  }

  private fun openStorePage(context: Context, pkg: String, name: String): String {
    return try {
      val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(market)
      "Opening Play Store to install $name"
    } catch (_: Exception) {
      try {
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$pkg")).apply {
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(web)
        "Opening Play Store web page for $name"
      } catch (_: Exception) {
        "$name is not installed on this device"
      }
    }
  }
}
