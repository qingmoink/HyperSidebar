package com.qingmoink.hypersidebar

import androidx.compose.ui.graphics.vector.ImageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Close
import top.yukonga.miuix.kmp.icon.symbol.Cut
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.Home
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Link
import top.yukonga.miuix.kmp.icon.symbol.Lock
import top.yukonga.miuix.kmp.icon.symbol.Messages
import top.yukonga.miuix.kmp.icon.symbol.Mic
import top.yukonga.miuix.kmp.icon.symbol.Phone
import top.yukonga.miuix.kmp.icon.symbol.Photos
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Reset
import top.yukonga.miuix.kmp.icon.symbol.ScreenCapture
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Share
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.Update
import top.yukonga.miuix.kmp.icon.symbol.VolumeOff
import top.yukonga.miuix.kmp.symbol.toImageVector

private val cachedBack: ImageVector by lazy { MiuixIcons.Symbol.Back.toImageVector() }
private val cachedClose: ImageVector by lazy { MiuixIcons.Symbol.Close.toImageVector() }
private val cachedCut: ImageVector by lazy { MiuixIcons.Symbol.Cut.toImageVector() }
private val cachedDelete: ImageVector by lazy { MiuixIcons.Symbol.Delete.toImageVector() }
private val cachedFolder: ImageVector by lazy { MiuixIcons.Symbol.Folder.toImageVector() }
private val cachedHome: ImageVector by lazy { MiuixIcons.Symbol.Home.toImageVector() }
private val cachedInfo: ImageVector by lazy { MiuixIcons.Symbol.Info.toImageVector() }
private val cachedLink: ImageVector by lazy { MiuixIcons.Symbol.Link.toImageVector() }
private val cachedLock: ImageVector by lazy { MiuixIcons.Symbol.Lock.toImageVector() }
private val cachedMessages: ImageVector by lazy { MiuixIcons.Symbol.Messages.toImageVector() }
private val cachedMic: ImageVector by lazy { MiuixIcons.Symbol.Mic.toImageVector() }
private val cachedPhone: ImageVector by lazy { MiuixIcons.Symbol.Phone.toImageVector() }
private val cachedPhotos: ImageVector by lazy { MiuixIcons.Symbol.Photos.toImageVector() }
private val cachedRefresh: ImageVector by lazy { MiuixIcons.Symbol.Refresh.toImageVector() }
private val cachedReset: ImageVector by lazy { MiuixIcons.Symbol.Reset.toImageVector() }
private val cachedScreenCapture: ImageVector by lazy { MiuixIcons.Symbol.ScreenCapture.toImageVector() }
private val cachedSettings: ImageVector by lazy { MiuixIcons.Symbol.Settings.toImageVector() }
private val cachedShare: ImageVector by lazy { MiuixIcons.Symbol.Share.toImageVector() }
private val cachedTune: ImageVector by lazy { MiuixIcons.Symbol.Tune.toImageVector() }
private val cachedUpdate: ImageVector by lazy { MiuixIcons.Symbol.Update.toImageVector() }
private val cachedVolumeOff: ImageVector by lazy { MiuixIcons.Symbol.VolumeOff.toImageVector() }

internal val MiuixIcons.Back: ImageVector get() = cachedBack
internal val MiuixIcons.Close: ImageVector get() = cachedClose
internal val MiuixIcons.Cut: ImageVector get() = cachedCut
internal val MiuixIcons.Delete: ImageVector get() = cachedDelete
internal val MiuixIcons.Folder: ImageVector get() = cachedFolder
internal val MiuixIcons.Home: ImageVector get() = cachedHome
internal val MiuixIcons.Info: ImageVector get() = cachedInfo
internal val MiuixIcons.Link: ImageVector get() = cachedLink
internal val MiuixIcons.Lock: ImageVector get() = cachedLock
internal val MiuixIcons.Messages: ImageVector get() = cachedMessages
internal val MiuixIcons.Mic: ImageVector get() = cachedMic
internal val MiuixIcons.Phone: ImageVector get() = cachedPhone
internal val MiuixIcons.Photos: ImageVector get() = cachedPhotos
internal val MiuixIcons.Refresh: ImageVector get() = cachedRefresh
internal val MiuixIcons.Reset: ImageVector get() = cachedReset
internal val MiuixIcons.ScreenCapture: ImageVector get() = cachedScreenCapture
internal val MiuixIcons.Settings: ImageVector get() = cachedSettings
internal val MiuixIcons.Share: ImageVector get() = cachedShare
internal val MiuixIcons.Tune: ImageVector get() = cachedTune
internal val MiuixIcons.Update: ImageVector get() = cachedUpdate
internal val MiuixIcons.VolumeOff: ImageVector get() = cachedVolumeOff
