package com.luna.vpn.auth

object LunaAuthConfig {
    // Update this after running `npx wrangler deploy` in C:\Users\Ammarrosh\luna-auth-worker
    // Tip: Binding a custom domain on Cloudflare is even more reliable on Iranian ISPs.
    const val BASE_URL: String = "https://luna-auth-worker.theaglepubg.workers.dev"
}