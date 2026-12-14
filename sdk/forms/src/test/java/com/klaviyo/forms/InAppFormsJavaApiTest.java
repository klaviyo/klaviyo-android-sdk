package com.klaviyo.forms;

import com.klaviyo.analytics.Klaviyo;
import com.klaviyo.fixtures.BaseTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

/**
 * Tests to verify the In-App Forms API is accessible from Java.
 */
public class InAppFormsJavaApiTest extends BaseTest {

    @Before
    public void setup() {
        super.setup();
        InAppFormsMock.setup();
    }

    @After
    public void teardown() {
        InAppFormsMock.teardown();
        super.cleanup();
    }

    @Test
    public void testRegisterForInAppFormsWithConfig() {
        InAppFormsConfig config = new InAppFormsConfig();

        Klaviyo result = InAppFormsKt.registerForInAppForms(Klaviyo.INSTANCE, config);

        assertEquals(Klaviyo.INSTANCE, result);
        InAppFormsMock.verifyRegisterForInAppFormsCalled();
    }

    @Test
    public void testUnregisterFromInAppForms() {
        Klaviyo result = InAppFormsKt.unregisterFromInAppForms(Klaviyo.INSTANCE);

        assertEquals(Klaviyo.INSTANCE, result);
        InAppFormsMock.verifyUnregisterFromInAppFormsCalled();
    }

    @Test
    public void testInAppFormsConfigConstructors() {
        // No-arg constructor uses default 1 hour timeout
        InAppFormsConfig defaultConfig = new InAppFormsConfig();
        assertNotNull(defaultConfig);

        // Int constructor for custom timeout in seconds
        InAppFormsConfig customConfig = new InAppFormsConfig(1800);
        assertNotNull(customConfig);
        assertNotNull(new InAppFormsConfig(1800, 30));
        assertNotNull(new InAppFormsConfig(1800, 30, 20));
    }

    @Test
    public void testFailureHandlerConstructorsAcceptJavaSam() {
        InAppFormsFailureHandler handler = () -> {};
        assertSame(handler, new InAppFormsConfig(handler).getOnFailure());
        assertSame(handler, new InAppFormsConfig(1800, handler).getOnFailure());
        assertSame(handler, new InAppFormsConfig(1800, 30, handler).getOnFailure());
        assertSame(handler, new InAppFormsConfig(1800, 30, 20, handler).getOnFailure());
    }

    @Test
    public void testKlaviyoInstanceAccessibleForExtensions() {
        assertNotNull(Klaviyo.INSTANCE);
    }

    @Test
    public void testKlaviyoFormsRegisterDefault() {
        KlaviyoForms.registerForInAppForms();
        InAppFormsMock.verifyKlaviyoFormsRegisterCalledNoArg();
    }

    @Test
    public void testKlaviyoFormsRegisterWithConfig() {
        InAppFormsConfig config = new InAppFormsConfig(1800);
        KlaviyoForms.registerForInAppForms(config);
        InAppFormsMock.verifyKlaviyoFormsRegisterCalled();
    }

    @Test
    public void testStartFormsPreview() {
        Klaviyo result = InAppFormsKt.startFormsPreview(Klaviyo.INSTANCE, "token");
        assertEquals(Klaviyo.INSTANCE, result);
        InAppFormsMock.verifyStartFormsPreviewCalled();
    }

    @Test
    public void testEndFormsPreview() {
        Klaviyo result = InAppFormsKt.endFormsPreview(Klaviyo.INSTANCE);
        assertEquals(Klaviyo.INSTANCE, result);
        InAppFormsMock.verifyEndFormsPreviewCalled();
    }

    @Test
    public void testKlaviyoFormsStartAndEndPreview() {
        KlaviyoForms.startFormsPreview("token");
        KlaviyoForms.endFormsPreview();
        InAppFormsMock.verifyKlaviyoFormsStartPreviewCalled();
        InAppFormsMock.verifyKlaviyoFormsEndPreviewCalled();
    }

    @Test
    public void testKlaviyoFormsHandlePreviewLinkForwardsToProvider() {
        String link = "myapp://home?klaviyo-forms-preview=abcdefghijklmnopqrstuvwxyzABCDEFGHIJ0123-_6";
        InAppFormsMock.unmockKlaviyoForms();
        InAppFormsMock.registerPreviewLinkProvider(link, true);
        try {
            assertEquals(true, KlaviyoForms.handleFormsPreviewLink(InAppFormsMock.uri(link)));
            assertEquals(false, KlaviyoForms.handleFormsPreviewLink(InAppFormsMock.uri("myapp://home")));
            InAppFormsMock.verifyPreviewLinkForwarded(link);
        } finally {
            InAppFormsMock.unregisterPreviewLinkProvider();
        }
    }

    @Test
    public void testKlaviyoFormsUnregister() {
        KlaviyoForms.unregisterFromInAppForms();
        InAppFormsMock.verifyKlaviyoFormsUnregisterCalled();
    }

    @Test
    public void testRegisterFormLifecycleHandler() {
        FormLifecycleHandler callback = (event) -> {};
        Klaviyo result = InAppFormsKt.registerFormLifecycleHandler(Klaviyo.INSTANCE, callback);
        assertEquals(Klaviyo.INSTANCE, result);
    }

    @Test
    public void testUnregisterFormLifecycleHandler() {
        Klaviyo result = InAppFormsKt.unregisterFormLifecycleHandler(Klaviyo.INSTANCE);
        assertEquals(Klaviyo.INSTANCE, result);
    }

    @Test
    public void testKlaviyoFormsRegisterLifecycleHandler() {
        FormLifecycleHandler callback = (event) -> {};
        KlaviyoForms.registerFormLifecycleHandler(callback);
    }

    @Test
    public void testKlaviyoFormsUnregisterLifecycleHandler() {
        KlaviyoForms.unregisterFormLifecycleHandler();
    }

    @Test
    public void testRegisterSynchronousDisplayHandlerFromJava() {
        KlaviyoForms.registerFormWillDisplayHandler(form -> !"BLOCKED".equals(form.getFormId()));
        KlaviyoForms.unregisterFormWillDisplayHandler();
    }

    @Test
    public void testFormCtaClickedAccessibleFromJava() {
        // Confirms the CTA lifecycle case and its getters (including the Uri-typed
        // deepLinkUrl, which also carries external browser URLs) are reachable from
        // Java in a FormLifecycleHandler lambda.
        FormLifecycleHandler callback = (event) -> {
            if (event instanceof FormLifecycleEvent.FormCtaClicked) {
                FormLifecycleEvent.FormCtaClicked ctaClicked =
                        (FormLifecycleEvent.FormCtaClicked) event;
                String ignored = ctaClicked.getButtonLabel()
                        + ctaClicked.getDeepLinkUrl().toString()
                        + ctaClicked.getFormId()
                        + ctaClicked.getFormName();
            }
        };
        KlaviyoForms.registerFormLifecycleHandler(callback);
    }
}
