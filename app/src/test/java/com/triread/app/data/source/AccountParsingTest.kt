package com.triread.app.data.source

import com.triread.app.data.source.esj.EsjSession
import com.triread.app.data.source.novelia.NoveliaAuth
import com.triread.app.data.source.wenku8.Wenku8Session
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AccountParsingTest {

    @Test
    fun noveliaTokenReadsFlatAndNestedShapes() {
        assertEquals(
            "eyJhbGciOiJIUzI1NiJ9.payload.sig",
            NoveliaAuth.parseToken("""{"token":"eyJhbGciOiJIUzI1NiJ9.payload.sig"}"""),
        )
        assertEquals(
            "tok-1234567890abcdef",
            NoveliaAuth.parseToken("""{"code":0,"data":{"access_token":"tok-1234567890abcdef"}}"""),
        )
        assertEquals(
            "jwt.value.here",
            NoveliaAuth.parseToken("""{"jwt":"jwt.value.here"}"""),
        )
        assertNull(NoveliaAuth.parseToken("""{"code":401,"message":"bad credentials"}"""))
        assertNull(NoveliaAuth.parseToken("not json"))
    }

    @Test
    fun wenku8LoginLabelNeedsJieqiCookies() {
        assertNull(Wenku8Session.loginLabelFromCookie("PHPSESSID=abc; cf_clearance=xyz"))
        assertEquals(
            "测试",
            Wenku8Session.loginLabelFromCookie("PHPSESSID=abc; jieqiUserInfo=userid|1; jieqiUserName=%E6%B5%8B%E8%AF%95"),
        )
        assertEquals(
            "已登录",
            Wenku8Session.loginLabelFromCookie("jieqiUserKey=123456"),
        )
    }

    @Test
    fun esjLoginLabelNeedsMemberCookies() {
        assertNull(EsjSession.loginLabelFromCookie("ews_token=guest; ews_key=guest"))
        assertEquals("已登录", EsjSession.loginLabelFromCookie("ews_token=guest; e_key=abc"))
        assertEquals("已登录", EsjSession.loginLabelFromCookie("last_uid=42; e_token=def"))
    }
}
