# ECH 信任管理器由 Conscrypt 反射调用（getNetworkSecurityPolicy / 三参数 checkServerTrusted），R8 不能裁掉
-keep class top.yogiczy.mytv.core.data.network.EchRequiredTrustManager { *; }
-dontwarn org.conscrypt.**
