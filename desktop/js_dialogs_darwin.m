//go:build cgo

#import <Cocoa/Cocoa.h>
#import <WebKit/WebKit.h>
#import <objc/runtime.h>

static NSAlert *makeDialog(NSString *message, BOOL canCancel) {
    NSAlert *alert = [[NSAlert alloc] init];
    alert.messageText = message ?: @"";
    [alert addButtonWithTitle:@"OK"];
    if (canCancel) {
        [alert addButtonWithTitle:@"Cancel"];
    }
    return alert;
}

static void showDialog(NSAlert *alert, WKWebView *webView, void (^completion)(NSModalResponse)) {
    NSWindow *window = webView.window;
    if (window) {
        [alert beginSheetModalForWindow:window completionHandler:completion];
    } else {
        completion([alert runModal]);
    }
}

static void runAlert(id self, SEL cmd, WKWebView *webView, NSString *message,
                     WKFrameInfo *frame, void (^completion)(void)) {
    showDialog(makeDialog(message, NO), webView, ^(NSModalResponse response) {
        completion();
    });
}

static void runConfirm(id self, SEL cmd, WKWebView *webView, NSString *message,
                       WKFrameInfo *frame, void (^completion)(BOOL)) {
    showDialog(makeDialog(message, YES), webView, ^(NSModalResponse response) {
        completion(response == NSAlertFirstButtonReturn);
    });
}

static void runPrompt(id self, SEL cmd, WKWebView *webView, NSString *prompt,
                      NSString *defaultText, WKFrameInfo *frame, void (^completion)(NSString *)) {
    NSAlert *alert = makeDialog(prompt, YES);
    NSTextField *input = [[NSTextField alloc] initWithFrame:NSMakeRect(0, 0, 260, 24)];
    input.stringValue = defaultText ?: @"";
    alert.accessoryView = input;
    alert.window.initialFirstResponder = input;

    showDialog(alert, webView, ^(NSModalResponse response) {
        completion(response == NSAlertFirstButtonReturn ? input.stringValue : nil);
    });
}

static void addDialogMethod(Class cls, SEL selector, IMP implementation) {
    struct objc_method_description method =
        protocol_getMethodDescription(@protocol(WKUIDelegate), selector, NO, YES);
    if (method.types) {
        class_addMethod(cls, selector, implementation, method.types);
    }
}

void installWailsJSDialogs(void) {
    // Wails sets its context as the WKWebView UI delegate. Add only missing methods.
    Class cls = objc_getClass("WailsContext");
    if (!cls) {
        return;
    }

    addDialogMethod(cls,
        @selector(webView:runJavaScriptAlertPanelWithMessage:initiatedByFrame:completionHandler:),
        (IMP)runAlert);
    addDialogMethod(cls,
        @selector(webView:runJavaScriptConfirmPanelWithMessage:initiatedByFrame:completionHandler:),
        (IMP)runConfirm);
    addDialogMethod(cls,
        @selector(webView:runJavaScriptTextInputPanelWithPrompt:defaultText:initiatedByFrame:completionHandler:),
        (IMP)runPrompt);
}
