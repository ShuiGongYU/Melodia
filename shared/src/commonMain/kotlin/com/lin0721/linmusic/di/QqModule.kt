package com.lin0721.linmusic.di

import com.lin0721.linmusic.core.qq.QqAuthProvider
import com.lin0721.linmusic.core.qq.QqAuthService
import com.lin0721.linmusic.core.qq.QqCgiClient
import com.lin0721.linmusic.core.qq.QqConfig
import org.koin.dsl.module

// QQ 音乐独立 Web 协议网络与鉴权模块
val qqModule = module {
    single { QqConfig() }
    single { QqCgiClient(get(), get()) }
    single { QqAuthService(get()) }
    single { QqAuthProvider(get(), get()) }
}
