package com.winlator.cmod.core;

import android.content.Context;

import org.junit.Test;

import java.lang.reflect.Modifier;

import static org.junit.Assert.assertTrue;

public class GPUInformationTest {
    @Test public void allVulkanQueriesShareTheClassLock() throws Exception {
        for (String name : new String[]{"getRenderer", "getVendorID", "getVulkanVersion",
                "enumerateExtensions", "isAdrenoGPU", "recoverFromProbeCrash"}) {
            Class<?>[] args = name.startsWith("get") || name.equals("enumerateExtensions")
                    ? new Class<?>[]{String.class, Context.class} : new Class<?>[]{Context.class};
            int flags = GPUInformation.class.getDeclaredMethod(name, args).getModifiers();
            assertTrue(name, Modifier.isStatic(flags) && Modifier.isSynchronized(flags));
        }
    }
}
