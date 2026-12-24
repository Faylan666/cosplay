package com.cos.common;

import android.content.*;
import android.widget.EditText;
import javax.crypto.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={23,34})
public class ApiVaultTest {
    @Test public void authenticatedEndpoint() throws Exception {
        SecretKey key = KeyGenerator.getInstance("AES").generateKey();
        String base = "https://example.org/api", value = "syntheticCredential";
        String box = ApiVault.seal(key,base,value);
        assertNotEquals(box,ApiVault.seal(key,base,value));
        assertFalse(box.contains(value));
        assertEquals(value,ApiVault.open(key,base,box));
        assertThrows(java.security.GeneralSecurityException.class,()->ApiVault.open(key,base+"/other",box));
    }

    @Test public void endpointEditClearsExistingCredential() {
        Context ctx=RuntimeEnvironment.getApplication();
        SharedPreferences prefs=ctx.getSharedPreferences("vault",0);
        prefs.edit().putString("key","legacy").commit();
        String base="https://example.org";
        assertEquals("legacy",ApiVault.read(prefs,base));
        assertEquals("",ApiVault.read(prefs,"https://example.net"));
        EditText key=new EditText(ctx), address=new EditText(ctx);
        key.setText("legacy");
        address.setText(base);
        ApiVault.bind(prefs,address,key);
        address.setText("https://example.net");
        assertEquals(0,key.length());
        assertFalse(key.isSaveEnabled());
        SharedPreferences.Editor edit=prefs.edit();
        assertTrue(ApiVault.save(edit,base,""));
        edit.commit();
        assertFalse(prefs.contains("key"));
        assertEquals("",ApiVault.read(prefs,base));
    }
}
