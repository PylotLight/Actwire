// macOS-only bridge: NSStatusItem and public, permission-gated Accessibility.
// No coordinate actions; geometry below is solely a conservative visibility filter.
#import <AppKit/AppKit.h>
#import <ApplicationServices/ApplicationServices.h>
#import <CoreGraphics/CoreGraphics.h>
#import <stdint.h>
#import <stdbool.h>
#import <string.h>
#import <mach/mach_time.h>
#import <time.h>
#import <math.h>

extern uint64_t blood_ui_post_event(uint64_t host, uint64_t kind, uint64_t mods, int64_t a, int64_t b);
enum { MENU_EVENT = 1002, MENU_TOGGLE = 1, MENU_ACCESS = 2, MENU_QUIT = 3, MENU_CONFIRM = 4, MENU_CANCEL = 5, MENU_TEST = 6 };

@interface ActwireMenu : NSObject <NSMenuDelegate>
@property(nonatomic,assign) uint64_t host;
@property(nonatomic,strong) NSStatusItem *item;
@property(nonatomic,strong) NSMenuItem *toggle;
@property(nonatomic,strong) NSMenuItem *confirm;
@property(nonatomic,strong) NSMenuItem *cancel;
@property(nonatomic,strong) NSMenuItem *access;
@property(nonatomic,strong) NSMenuItem *test;
@property(nonatomic,assign) BOOL setupPending;
@end
@implementation ActwireMenu
- (void)post:(NSMenuItem *)sender {
    if (self.host) (void)blood_ui_post_event(self.host, MENU_EVENT, 0, sender.tag, 0);
}
- (void)menuNeedsUpdate:(NSMenu *)menu {
    (void)menu;
    BOOL trusted = AXIsProcessTrusted();
    self.access.title = trusted ? @"Voice Control Ready" : self.setupPending ? @"Open Accessibility Settings…" : @"Set Up Voice Control…";
    self.access.enabled = !trusted;
}
@end
static ActwireMenu *menu;
static NSMenuItem *menu_entry(NSMenu *m, NSString *title, NSInteger action, ActwireMenu *target) {
    NSMenuItem *item = [[NSMenuItem alloc] initWithTitle:title action:@selector(post:) keyEquivalent:@""];
    item.target = target; item.tag = action;
    [m addItem:item]; return item;
}
uint32_t actwire_mac_menu_open(uint64_t host) {
    @autoreleasepool {
        if (!host || menu) return 0;
        menu = [ActwireMenu new]; menu.host = host;
        menu.item = [NSStatusBar.systemStatusBar statusItemWithLength:NSVariableStatusItemLength];
        if (!menu.item.button) { if (menu.item) [NSStatusBar.systemStatusBar removeStatusItem:menu.item]; menu = nil; return 0; }
        NSImage *drop = [NSImage imageWithSystemSymbolName:@"drop.fill" accessibilityDescription:@"Actwire"];
        drop.template = YES; menu.item.button.image = drop;
        if (!drop) menu.item.button.title = @"Actwire";
        menu.item.button.toolTip = @"Actwire — local voice commands";
        NSMenu *m = [[NSMenu alloc] initWithTitle:@"Actwire"];
        m.autoenablesItems = NO; m.delegate = menu;
        NSString *version = [NSBundle.mainBundle objectForInfoDictionaryKey:@"CFBundleShortVersionString"] ?: @"development";
        NSString *revision = [NSBundle.mainBundle objectForInfoDictionaryKey:@"ActwireBuildCommit"] ?: @"source";
        NSMenuItem *build = [[NSMenuItem alloc] initWithTitle:[NSString stringWithFormat:@"Actwire %@ · %@",version,revision] action:NULL keyEquivalent:@""];
        build.enabled = NO; [m addItem:build]; [m addItem:NSMenuItem.separatorItem];
        menu.toggle = menu_entry(m, @"Start Listening", MENU_TOGGLE, menu);
        menu.confirm = menu_entry(m, @"Confirm Proposal", MENU_CONFIRM, menu);
        menu.cancel = menu_entry(m, @"Cancel Proposal", MENU_CANCEL, menu);
        menu.confirm.hidden = YES; menu.cancel.hidden = YES;
        [m addItem:NSMenuItem.separatorItem];
        menu.access = menu_entry(m, @"Set Up Voice Control…", MENU_ACCESS, menu);
        menu.test = menu_entry(m, @"Open Command Test", MENU_TEST, menu);
        [m addItem:NSMenuItem.separatorItem];
        menu_entry(m, @"Quit Actwire", MENU_QUIT, menu);
        menu.item.menu = m;
        return 1;
    }
}
void actwire_mac_menu_update(uint32_t state, uint32_t proposal, uint32_t setup, const uint8_t *text, size_t textLen) {
    @autoreleasepool {
        if (!menu) return;
        menu.toggle.title = state == 2 ? @"Stop Listening" : (state == 1 || state == 3) ? @"Cancel Listening" : @"Start Listening";
        menu.toggle.hidden = proposal != 0;
        menu.confirm.hidden = proposal == 0; menu.cancel.hidden = proposal == 0;
        if (proposal && textLen) {
            NSString *title = [[NSString alloc] initWithBytes:text length:textLen encoding:NSUTF8StringEncoding];
            menu.confirm.title = title ? [NSString stringWithFormat:@"Confirm — %@",title] : @"Confirm Proposal";
            menu.confirm.enabled = title != nil;
        }
        menu.setupPending = setup == 9 || setup == 11;
        menu.access.hidden = proposal != 0 || state == 1 || state == 2 || state == 3;
        menu.test.enabled = !menu.access.hidden;
        [menu menuNeedsUpdate:menu.item.menu];
    }
}
void actwire_mac_menu_close(void) {
    if (!menu) return;
    menu.host = 0;
    [NSStatusBar.systemStatusBar removeStatusItem:menu.item];
    menu = nil;
}

uint32_t actwire_mac_ax_trusted(void) {
    // Query only; never calls the prompting API.
    return AXIsProcessTrusted() ? 1 : 0;
}

uint32_t actwire_mac_ax_setup_hint(void) {
    @autoreleasepool {
        // One non-modal cue per install/profile. Not a permission request.
        if (AXIsProcessTrusted()) return 0;
        NSUserDefaults *prefs = NSUserDefaults.standardUserDefaults;
        NSString *key = @"ActwireVoiceControlSetupCueSeen";
        if ([prefs boolForKey:key]) return 0;
        [prefs setBool:YES forKey:key];
        return 1;
    }
}

uint32_t actwire_mac_ax_open_settings(void) {
    @autoreleasepool {
        // Apple documents NSWorkspace URL opening, not a stable pane URL.
        // Attempt this commonly supported deep link, then launch System Settings
        // itself if the OS rejects it. The HUD always includes manual navigation.
        NSWorkspace *workspace = NSWorkspace.sharedWorkspace;
        NSURL *pane = [NSURL URLWithString:@"x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility"];
        if (pane && [workspace openURL:pane]) return 2;
        NSURL *settings = [workspace URLForApplicationWithBundleIdentifier:@"com.apple.systempreferences"];
        if (settings && [workspace openURL:settings]) return 3;
        return 4;
    }
}

uint32_t actwire_mac_ax_request(void) {
    @autoreleasepool {
        // Exactly one prompt attempt per deliberate Enable action. Apple says the
        // request is asynchronous; its return value is the current trust status,
        // not the user's decision. Never auto-retry or prompt while listening.
        if (AXIsProcessTrusted()) return 1;
        NSDictionary *opts = @{(__bridge NSString *)kAXTrustedCheckOptionPrompt:@YES};
        if (AXIsProcessTrustedWithOptions((__bridge CFDictionaryRef)opts)) return 1;
        return actwire_mac_ax_open_settings();
    }
}

@interface ActwireCandidate : NSObject
@property(nonatomic,strong) id element;
@property(nonatomic,strong) NSString *label;
@property(nonatomic,strong) NSString *role;
@property(nonatomic,assign) CGRect bounds;
@property(nonatomic,assign) BOOL webContent;
@property(nonatomic,assign) BOOL browserChrome;
@end
@implementation ActwireCandidate
@end
static NSRunningApplication *armedApp;
static id armedWindow;
static id fixtureReceipt;
static NSArray<ActwireCandidate *> *fresh;
static ActwireCandidate *proposed;
static CFAbsoluteTime expires;
static CFAbsoluteTime deadline;
static const NSUInteger maxDepth = 64;
static NSUInteger nodeBudget = 400;
static BOOL hintMode = NO, protectedObservation = NO, chromeOnly = NO, visibleSubset = NO;
static NSRunningApplication *hintApp;
static id hintWindow;
static NSArray<ActwireCandidate *> *hinted;
static NSMutableArray<NSPanel *> *hintPanels;
static CFAbsoluteTime hintExpiry, nextHintCheck;
static bool same_process(NSRunningApplication *a, NSRunningApplication *b) {
    return a && b && !a.terminated && !b.terminated &&
        a.processIdentifier == b.processIdentifier &&
        [a.bundleIdentifier isEqualToString:b.bundleIdentifier] &&
        a.launchDate && b.launchDate && [a.launchDate isEqual:b.launchDate];
}
static bool browser_app(NSRunningApplication *a) {
    NSString *b=a.bundleIdentifier.lowercaseString;
    for (NSString *part in @[@"safari",@"chrome",@"chromium",@"firefox",@"brave",@"opera",@"vivaldi",@"browser",@"surffish",@"microsoft.edgemac",@"thebrowsercompany"]) {
        if ([b containsString:part]) return true;
    }
    return false;
}
static const NSUInteger maxCandidates = 192;
static const NSUInteger maxBytes = 65536;

static id attr(AXUIElementRef e, CFStringRef key, AXError *error) {
    CFTypeRef value = NULL;
    AXError result = AXUIElementCopyAttributeValue(e, key, &value);
    if (error) *error = result;
    if (result != kAXErrorSuccess) { if (value) CFRelease(value); return nil; }
    return CFBridgingRelease(value);
}
static NSString *string_attr(AXUIElementRef e, CFStringRef key) {
    id v = attr(e,key,NULL);
    return [v isKindOfClass:NSString.class] ? v : nil;
}
static bool ax_element(id v) {
    return v && CFGetTypeID((__bridge CFTypeRef)v) == AXUIElementGetTypeID();
}
static AXUIElementRef element(id v) { return (__bridge AXUIElementRef)v; }
static bool same(id a, id b) { return a && b && CFEqual((__bridge CFTypeRef)a, (__bridge CFTypeRef)b); }
static bool true_attr(AXUIElementRef e, CFStringRef key) {
    id v = attr(e,key,NULL); return [v isKindOfClass:NSNumber.class] && [v boolValue];
}
static NSString *label_text(NSString *s) {
    if (!s.length) return @"";
    NSMutableCharacterSet *bad = [NSCharacterSet.whitespaceAndNewlineCharacterSet mutableCopy];
    [bad formUnionWithCharacterSet:NSCharacterSet.controlCharacterSet];
    // Strip directional controls as well; never display deceptive or multi-line action labels.
    [bad addCharactersInString:@"\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069"];
    NSArray *parts = [s componentsSeparatedByCharactersInSet:bad];
    return [[parts filteredArrayUsingPredicate:[NSPredicate predicateWithBlock:^BOOL(NSString *part, __unused NSDictionary *bindings) { return part.length > 0; }]] componentsJoinedByString:@" "];
}
static bool protected_app(NSRunningApplication *a) {
    if (!a || a.terminated || a.processIdentifier == NSProcessInfo.processInfo.processIdentifier ||
        a.activationPolicy != NSApplicationActivationPolicyRegular || !a.bundleIdentifier.length) return true;
    NSString *b = a.bundleIdentifier.lowercaseString;
    for (NSString *prefix in @[@"com.apple.system", @"com.apple.security", @"com.apple.login", @"com.apple.keychain", @"com.apple.coreauth", @"com.apple.authorization", @"com.apple.usernotification", @"com.apple.authentication", @"com.apple.password", @"com.apple.icloud", @"com.apple.setup", @"com.apple.appstore", @"com.apple.app-store", @"com.apple.installer", @"com.apple.terminal", @"com.apple.screensharing", @"com.apple.remote", @"com.apple.finder"]) {
        if ([b hasPrefix:prefix]) return true;
    }
    // Third-party credential managers are also outside this first proof.
    for (NSString *part in @[@"1password", @"bitwarden", @"lastpass", @"keepass", @"dashlane", @"authenticator", @"password", @"keychain", @"securityagent"]) if ([b containsString:part]) return true;
    // Browsers are now supported through visible semantic AX controls.
    // Continue excluding credential, commerce, messaging and terminal apps.
    for (NSString *part in @[@"mail", @"message", @"signal", @"telegram", @"whatsapp", @"discord", @"slack", @"teams", @"zoom", @"bank", @"finance", @"wallet", @"payment", @"paypal", @"shop", @"amazon", @"commerce", @"terminal", @"iterm", @"dropfish", @"kitty", @"alacritty", @"wezterm"]) if ([b containsString:part]) return true;
    return false;
}
static bool same_app(NSRunningApplication *now) {
    return !protected_app(now) && same_process(now,armedApp);
}
static bool sensitive_text(NSString *s) {
    NSString *text = s.lowercaseString;
    for (NSString *part in @[@"password", @"passcode", @"verification code", @"security code", @"credit card", @"permission", @"accessibility", @"authorize", @"authorise", @"allow", @"trust", @"pay", @"purchase", @"buy", @"transfer", @"delete", @"erase", @"remove", @"reset", @"send", @"submit", @"install", @"uninstall", @"sign in", @"log in", @"login", @"unlock", @"authenticate", @"approve", @"confirm", @"continue", @"subscribe", @"checkout", @"donate", @"publish", @"post", @"share", @"upload", @"download", @"save", @"agree", @"accept", @"call", @"registration", @"register", @"emergency"]) if ([text containsString:part]) return true;
    return false;
}
static bool blocked_node(AXUIElementRef e, NSString *role, NSString *subrole) {
    if (true_attr(e, CFSTR("AXModal"))) return true;
    for (NSString *r in @[@"AXSheet", @"AXDialog", @"AXAlert", @"AXSystemDialog", @"AXPopover", @"AXSecureTextField", @"AXPasswordField"]) {
        if ([role isEqualToString:r] || [subrole isEqualToString:r]) return true;
    }
    return [role isEqualToString:@"AXTextField"] && ([subrole.lowercaseString containsString:@"secure"] || [subrole.lowercaseString containsString:@"password"]);
}
static BOOL role_ok(NSString *r) {
    return [@[@"AXButton", @"AXCheckBox", @"AXRadioButton", @"AXLink", @"AXTab", @"AXMenuButton", @"AXPopUpButton", @"AXDisclosureTriangle"] containsObject:r ?: @""];
}
static BOOL pressable(AXUIElementRef e) {
    CFArrayRef actions = NULL;
    AXError result = AXUIElementCopyActionNames(e,&actions);
    BOOL yes = result == kAXErrorSuccess && actions && CFArrayContainsValue(actions, CFRangeMake(0, CFArrayGetCount(actions)), kAXPressAction);
    if (actions) CFRelease(actions); return yes;
}
static BOOL frame(AXUIElementRef e, CGRect *r) {
    id pos = attr(e,kAXPositionAttribute,NULL), size = attr(e,kAXSizeAttribute,NULL);
    CGPoint p = CGPointZero; CGSize s = CGSizeZero;
    if (!pos || !size || CFGetTypeID((__bridge CFTypeRef)pos) != AXValueGetTypeID() || CFGetTypeID((__bridge CFTypeRef)size) != AXValueGetTypeID()) return NO;
    if (!AXValueGetValue((__bridge AXValueRef)pos,kAXValueCGPointType,&p) || !AXValueGetValue((__bridge AXValueRef)size,kAXValueCGSizeType,&s)) return NO;
    if (s.width < 1 || s.height < 1) return NO;
    *r = CGRectMake(p.x,p.y,s.width,s.height);
    return !CGRectIsNull(*r) && !CGRectIsInfinite(*r);
}
// Nonactivating, click-through target flash. The AX rectangle is converted
// from global top-left display coordinates to AppKit global coordinates.
// It never changes the selected app, captures screen pixels or injects input.
@interface ActwireOutline : NSView
@property(nonatomic,strong) NSColor *ink;
@end
@implementation ActwireOutline
- (void)drawRect:(NSRect)dirtyRect {
    (void)dirtyRect;
    [self.ink setStroke];
    NSBezierPath *path=[NSBezierPath bezierPathWithRoundedRect:NSInsetRect(self.bounds,2,2) xRadius:6 yRadius:6];
    path.lineWidth=3; [path stroke];
}
@end
static NSPanel *outlinePanel;
static uint64_t outlineGeneration;
static void flash_target(CGRect rect, BOOL uncertain) {
    NSScreen *primary=NSScreen.screens.firstObject;
    if (!primary || CGRectIsEmpty(rect) || CGRectIsInfinite(rect)) return;
    NSRect r=NSMakeRect(rect.origin.x,NSMaxY(primary.frame)-CGRectGetMaxY(rect),rect.size.width,rect.size.height);
    if (!outlinePanel) {
        outlinePanel=[[NSPanel alloc] initWithContentRect:r
            styleMask:NSWindowStyleMaskBorderless|NSWindowStyleMaskNonactivatingPanel
            backing:NSBackingStoreBuffered defer:NO];
        outlinePanel.opaque=NO;
        outlinePanel.backgroundColor=NSColor.clearColor;
        outlinePanel.hasShadow=NO;
        outlinePanel.ignoresMouseEvents=YES;
        outlinePanel.hidesOnDeactivate=NO;
        outlinePanel.level=NSStatusWindowLevel;
        outlinePanel.collectionBehavior=NSWindowCollectionBehaviorCanJoinAllSpaces|NSWindowCollectionBehaviorFullScreenAuxiliary|NSWindowCollectionBehaviorIgnoresCycle;
    }
    ActwireOutline *view=[[ActwireOutline alloc] initWithFrame:NSMakeRect(0,0,r.size.width+8,r.size.height+8)];
    view.ink=uncertain ? [NSColor colorWithSRGBRed:1 green:0.74 blue:0.20 alpha:0.95] :
                        [NSColor colorWithSRGBRed:0.35 green:0.91 blue:0.76 alpha:0.95];
    outlinePanel.contentView=view;
    [outlinePanel setFrame:NSInsetRect(r,-4,-4) display:YES];
    [outlinePanel orderFrontRegardless];
    uint64_t token=++outlineGeneration;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW,600*NSEC_PER_MSEC),dispatch_get_main_queue(),^{
        if (token==outlineGeneration) [outlinePanel orderOut:nil];
    });
}
static BOOL on_screen(CGRect r) {
    CGDirectDisplayID screens[32]; uint32_t count = 0;
    if (CGGetActiveDisplayList(32,screens,&count) != kCGErrorSuccess) return NO;
    for (uint32_t i=0;i<count;i++) if (CGRectContainsRect(CGDisplayBounds(screens[i]),r)) return YES;
    return NO;
}
static NSString *control_label(AXUIElementRef e) {
    NSString *s = label_text(string_attr(e,kAXTitleAttribute));
    if (!s.length) s = label_text(string_attr(e,kAXDescriptionAttribute));
    return s;
}
static BOOL eligible(AXUIElementRef e, NSString *role, CGRect clip) {
    CGRect r;
    return role_ok(role) && true_attr(e,kAXEnabledAttribute) && !true_attr(e,CFSTR("AXHidden")) &&
        frame(e,&r) && CGRectContainsRect(clip,r) && on_screen(r) && pressable(e);
}
static BOOL walk(id node, CGRect clip, NSUInteger depth, CFMutableSetRef seen, NSMutableArray<ActwireCandidate *> *items, BOOL inWeb, BOOL inToolbar) {
    if (!ax_element(node) || depth >= maxDepth || CFSetGetCount(seen) >= nodeBudget || CFAbsoluteTimeGetCurrent() >= deadline) return NO;
    if (CFSetContainsValue(seen,(__bridge CFTypeRef)node)) return YES;
    CFSetAddValue(seen,(__bridge CFTypeRef)node);
    AXUIElementRef e = element(node);
    NSString *role = string_attr(e,kAXRoleAttribute);
    if (!role.length) return NO;
    NSString *subrole = string_attr(e,kAXSubroleAttribute);
    if (blocked_node(e,role,subrole)) { protectedObservation=YES; return NO; }
    inWeb=inWeb || [role isEqualToString:@"AXWebArea"] || [role isEqualToString:@"AXDocument"];
    inToolbar=inToolbar || [role isEqualToString:@"AXToolbar"];
    if (chromeOnly && inWeb) return YES; // intentionally scoped to native toolbar
    if ([armedApp.bundleIdentifier isEqualToString:@"io.github.pylotlight.actwire.commandtest"] &&
        [role isEqualToString:@"AXStaticText"] &&
        [string_attr(e,kAXIdentifierAttribute) isEqualToString:@"ActwireReceipt"]) fixtureReceipt = node;
    if (true_attr(e,CFSTR("AXHidden"))) return YES;
    id enabled = attr(e,kAXEnabledAttribute,NULL);
    if ([enabled isKindOfClass:NSNumber.class] && ![enabled boolValue]) return YES;
    if ([role isEqualToString:@"AXScrollArea"] || [role isEqualToString:@"AXWebArea"]) {
        CGRect r;
        if (frame(e,&r)) {
            clip = CGRectIntersection(clip,r);
            if (CGRectIsNull(clip) || CGRectIsEmpty(clip)) return YES;
        } else if ([role isEqualToString:@"AXScrollArea"]) return NO;
    }
    if ((!chromeOnly || (inToolbar && !inWeb)) && eligible(e,role,clip)) {
        NSString *label = control_label(e);
        if (label.length && !sensitive_text(label)) {
            if ([label lengthOfBytesUsingEncoding:NSUTF8StringEncoding] > 256 || items.count >= maxCandidates) return NO;
            CGRect bounds; if (!frame(e,&bounds)) return NO;
            ActwireCandidate *c = [ActwireCandidate new]; c.element = node; c.label = label; c.role = role; c.bounds=bounds; c.webContent=inWeb; c.browserChrome=inToolbar && !inWeb;
            [items addObject:c];
        }
    }
    // A numbered observation can skip decorative text leaves to spend its
    // bounded IPC budget on controls. Exact-label observation remains complete.
    if (hintMode && [role isEqualToString:@"AXStaticText"]) { visibleSubset=YES; return YES; }
    AXError err = kAXErrorSuccess;
    id children = nil;
    if (hintMode && ([role isEqualToString:@"AXScrollArea"] || [role isEqualToString:@"AXWebArea"])) {
        id visible=attr(e,CFSTR("AXVisibleChildren"),NULL);
        if ([visible isKindOfClass:NSArray.class] && [visible count]>0) { children=visible; visibleSubset=YES; }
    }
    if (!children) children = attr(e,kAXChildrenAttribute,&err);
    if (err != kAXErrorSuccess && err != kAXErrorNoValue && err != kAXErrorAttributeUnsupported) return NO;
    if (children && ![children isKindOfClass:NSArray.class]) return NO;
    // Exact label matching needs a complete tree. Number hints explicitly
    // identify an individual visible element and may use a bounded prefix.
    if ([children count] > nodeBudget && !hintMode) return NO;
    BOOL complete=YES;
    for (id child in children) {
        if (!walk(child,clip,depth+1,seen,items,inWeb,inToolbar)) {
            complete=NO;
            if (!hintMode || protectedObservation || CFSetGetCount(seen)>=nodeBudget ||
                items.count>=maxCandidates || CFAbsoluteTimeGetCurrent()>=deadline) return NO;
        }
    }
    return complete && CFAbsoluteTimeGetCurrent() < deadline;
}
static uint32_t write_text(NSString *s, uint8_t *out, size_t cap) {
    NSData *d = [s dataUsingEncoding:NSUTF8StringEncoding];
    if (!d || d.length > cap) return 0;
    if (d.length) memcpy(out,d.bytes,d.length);
    return (uint32_t)d.length;
}
void actwire_mac_ax_clear(void) {
    armedApp = nil; armedWindow = nil; fixtureReceipt = nil; fresh = nil; proposed = nil; expires = 0;
}
void actwire_mac_ax_arm(void) {
    @autoreleasepool {
        actwire_mac_ax_clear();
        NSRunningApplication *a = NSWorkspace.sharedWorkspace.frontmostApplication;
        if (!protected_app(a)) armedApp = a;
    }
}
// Current standard focused window and safe focused element; no editable values.
static id current_window(NSRunningApplication *app) {
    if (!app || !AXIsProcessTrusted()) return nil;
    AXUIElementRef ax=AXUIElementCreateApplication(app.processIdentifier);
    if (!ax) return nil;
    (void)AXUIElementSetMessagingTimeout(ax,0.08f);
    id window=attr(ax,kAXFocusedWindowAttribute,NULL);
    id focused=attr(ax,kAXFocusedUIElementAttribute,NULL);
    CFRelease(ax);
    if (!ax_element(window)) return nil;
    AXUIElementRef w=element(window);
    NSString *sub=string_attr(w,kAXSubroleAttribute);
    if (![sub isEqualToString:@"AXStandardWindow"] || blocked_node(w,@"AXWindow",sub) ||
        true_attr(w,kAXMinimizedAttribute) || sensitive_text(string_attr(w,kAXTitleAttribute) ?: @"")) return nil;
    // Reject focused sheets, secure fields and modal descendants even when
    // the rest of a large browser tree cannot be enumerated.
    id node=focused;
    CFAbsoluteTime focusedDeadline=CFAbsoluteTimeGetCurrent()+0.45;
    for (NSUInteger depth=0;ax_element(node) && depth<maxDepth;depth++) {
        if (CFAbsoluteTimeGetCurrent()>=focusedDeadline) return nil;
        if (same(node,window)) break;
        AXUIElementRef e=element(node);
        NSString *role=string_attr(e,kAXRoleAttribute);
        if (!role.length || blocked_node(e,role,string_attr(e,kAXSubroleAttribute))) return nil;
        if ([role isEqualToString:@"AXApplication"]) break;
        id parent=attr(e,kAXParentAttribute,NULL);
        if (!ax_element(parent) || same(parent,node)) break;
        node=parent;
    }
    return window;
}

static uint32_t observe(BOOL forHints, BOOL onlyChrome) {
    fresh=nil; fixtureReceipt=nil; protectedObservation=NO; hintMode=forHints; chromeOnly=onlyChrome; visibleSubset=NO;
    if (!AXIsProcessTrusted()) return 2;
    NSRunningApplication *now=NSWorkspace.sharedWorkspace.frontmostApplication;
    if (!same_app(now)) return 3;
    id window=current_window(now);
    if (!window || (armedWindow && !same(armedWindow,window))) return 4;
    CGRect clip;
    if (!frame(element(window),&clip)) return 4;
    nodeBudget=browser_app(now)?1100:400;
    deadline=CFAbsoluteTimeGetCurrent()+(browser_app(now)?2.8:1.8);
    NSMutableArray *items=[NSMutableArray array];
    CFMutableSetRef seen=CFSetCreateMutable(kCFAllocatorDefault,0,&kCFTypeSetCallBacks);
    if (!seen) return 5;
    BOOL complete=walk(window,clip,0,seen,items,NO,NO);
    CFRelease(seen);
    if (protectedObservation || !same_app(NSWorkspace.sharedWorkspace.frontmostApplication)) return 5;
    if (!complete && (!forHints || !items.count)) return 5;
    armedWindow=window; fresh=[items copy];
    return complete && !visibleSubset?1:6;
}

// 1 complete snapshot; 2 no permission; 3 foreground changed or prohibited;
// 4 no suitable window; 5 incomplete/unsafe/too-large tree. Partial observations
// are never passed to the label matcher.
uint32_t actwire_mac_ax_snapshot(uint8_t *out, size_t cap, uint32_t *length) {
    @autoreleasepool {
        *length=0;
        uint32_t status=observe(NO,NO);
        if (status!=1) { fresh=nil; return status; }
        NSMutableString *rows=[NSMutableString string];
        for (NSUInteger i=0;i<fresh.count;i++) [rows appendFormat:@"%lu\t%@\n",(unsigned long)(i+1),fresh[i].label];
        NSUInteger size=[rows lengthOfBytesUsingEncoding:NSUTF8StringEncoding];
        if (size>cap || size>maxBytes) { fresh=nil; return 5; }
        *length=write_text(rows,out,cap);
        return 1;
    }
}

uint32_t actwire_mac_ax_browser(void) {
    return browser_app(armedApp) && same_app(NSWorkspace.sharedWorkspace.frontmostApplication) ? 1 : 0;
}

// Native toolbar only: typed navigation intent selects exactly one supported
// visible semantic button. No webpage, address-bar editing or keyboard fallback.
// Returns snapshot status, 7 no match, 8 ambiguous.
uint32_t actwire_mac_ax_browser_nav(uint32_t direction, uint32_t *candidate) {
    @autoreleasepool {
        *candidate=0;
        if (!actwire_mac_ax_browser()) return 3;
        NSArray<NSString *> *aliases=nil;
        switch (direction) {
            case 1: aliases=@[@"back",@"go back"]; break;
            case 2: aliases=@[@"forward",@"go forward"]; break;
            case 3: aliases=@[@"new tab",@"open a new tab"]; break;
            default: return 7;
        }
        uint32_t status=observe(NO,YES);
        if (status!=1) return status;
        uint32_t found=0;
        for (NSUInteger i=0;i<fresh.count;i++) {
            ActwireCandidate *c=fresh[i];
            if (c.browserChrome && !c.webContent && [c.role isEqualToString:@"AXButton"] && [aliases containsObject:c.label.lowercaseString]) {
                if (found) { fresh=nil; return 8; }
                found=(uint32_t)i+1;
            }
        }
        if (!found) { fresh=nil; return 7; }
        *candidate=found; return 1;
    }
}

void actwire_mac_ax_hint_hide(void) {
    for (NSPanel *p in hintPanels) [p orderOut:nil];
    hintPanels=nil; hinted=nil; hintApp=nil; hintWindow=nil; hintExpiry=0; nextHintCheck=0;
}

static NSPanel *hint_panel(NSRect r, NSUInteger number) {
    NSPanel *p=[[NSPanel alloc] initWithContentRect:r
        styleMask:NSWindowStyleMaskBorderless|NSWindowStyleMaskNonactivatingPanel
        backing:NSBackingStoreBuffered defer:NO];
    p.opaque=NO; p.backgroundColor=[NSColor colorWithSRGBRed:0.11 green:0.12 blue:0.17 alpha:0.98];
    p.hasShadow=YES; p.ignoresMouseEvents=YES; p.hidesOnDeactivate=NO;
    p.level=NSStatusWindowLevel;
    p.collectionBehavior=NSWindowCollectionBehaviorCanJoinAllSpaces|NSWindowCollectionBehaviorFullScreenAuxiliary|NSWindowCollectionBehaviorIgnoresCycle;
    NSTextField *label=[NSTextField labelWithString:[NSString stringWithFormat:@"%lu",(unsigned long)number]];
    label.frame=NSMakeRect(0,2,r.size.width,r.size.height-4);
    label.alignment=NSTextAlignmentCenter;
    label.font=[NSFont monospacedDigitSystemFontOfSize:13 weight:NSFontWeightBold];
    label.textColor=[NSColor colorWithSRGBRed:0.43 green:0.95 blue:0.77 alpha:1];
    [p.contentView addSubview:label];
    [p orderFrontRegardless];
    return p;
}

// Build visible number hints from the bounded accessibility observation.
// Status 1 success (complete), 6 success (bounded subset), other status as snapshot.
uint32_t actwire_mac_ax_hint_show(uint32_t reuse, uint32_t *count) {
    @autoreleasepool {
        *count=0; actwire_mac_ax_hint_hide();
        // Reuse an immediately preceding complete exact-label snapshot when
        // a label was missing/ambiguous; selecting a hint still revalidates it.
        uint32_t status=(reuse && fresh.count && armedWindow && same_app(NSWorkspace.sharedWorkspace.frontmostApplication))?1:observe(YES,NO);
        if (status!=1 && status!=6) return status;
        NSScreen *primary=NSScreen.screens.firstObject;
        if (!primary) return 4;
        NSArray *sorted=[fresh sortedArrayUsingComparator:^NSComparisonResult(id left,id right) {
            ActwireCandidate *a=left,*b=right;
            CGFloat ay=CGRectGetMinY(a.bounds), by=CGRectGetMinY(b.bounds);
            if (ay<by) return NSOrderedAscending; if (ay>by) return NSOrderedDescending;
            CGFloat ax=CGRectGetMinX(a.bounds), bx=CGRectGetMinX(b.bounds);
            if (ax<bx) return NSOrderedAscending; if (ax>bx) return NSOrderedDescending;
            return NSOrderedSame;
        }];
        NSMutableArray *selected=[NSMutableArray array];
        NSMutableArray *positions=[NSMutableArray array];
        hintPanels=[NSMutableArray array];
        for (ActwireCandidate *c in sorted) {
            if (selected.count>=30) { status=6; break; }
            CGRect r=c.bounds;
            // At the upper-left of the target, inset inside the visible bounds.
            CGRect badge=CGRectMake(CGRectGetMinX(r),CGRectGetMinY(r),28,24);
            if (!on_screen(badge)) continue;
            BOOL overlap=NO;
            for (NSValue *v in positions) if (CGRectIntersectsRect(NSRectToCGRect(v.rectValue),badge)) { overlap=YES; break; }
            if (overlap) { status=6; continue; }
            NSRect native=NSMakeRect(badge.origin.x,NSMaxY(primary.frame)-CGRectGetMaxY(badge),28,24);
            [selected addObject:c];
            [positions addObject:[NSValue valueWithRect:NSRectFromCGRect(badge)]];
            [hintPanels addObject:hint_panel(native,selected.count)];
        }
        if (!selected.count) { actwire_mac_ax_hint_hide(); return 7; }
        hinted=[selected copy]; hintApp=armedApp; hintWindow=armedWindow;
        hintExpiry=CFAbsoluteTimeGetCurrent()+30; nextHintCheck=CFAbsoluteTimeGetCurrent()+0.6;
        *count=(uint32_t)hinted.count;
        fresh=nil; return status;
    }
}

static BOOL close_rect(CGRect a,CGRect b) {
    return fabs(a.origin.x-b.origin.x)<=4 && fabs(a.origin.y-b.origin.y)<=4 &&
           fabs(a.size.width-b.size.width)<=4 && fabs(a.size.height-b.size.height)<=4;
}

// Explicit number selection refers to the original AX element and position,
// not a later row/index or a fuzzy name. Revalidate its full ancestor path,
// clipping, role, label, window, current process and geometry.
static BOOL current_hint(ActwireCandidate *c,id window) {
    if (!c || !window || !ax_element(c.element)) return NO;
    CGRect clip,actual;
    if (!frame(element(window),&clip) || !frame(element(c.element),&actual) ||
        !close_rect(c.bounds,actual)) return NO;
    AXUIElementRef e=element(c.element);
    NSString *role=string_attr(e,kAXRoleAttribute);
    if (![role isEqualToString:c.role] || ![control_label(e) isEqualToString:c.label] || sensitive_text(c.label)) return NO;
    BOOL reached=NO,inWeb=NO,inToolbar=NO;
    CFAbsoluteTime revalidateDeadline=CFAbsoluteTimeGetCurrent()+0.9;
    id node=c.element;
    for (NSUInteger depth=0;ax_element(node) && depth<maxDepth;depth++) {
        if (CFAbsoluteTimeGetCurrent()>=revalidateDeadline) return NO;
        if (same(node,window)) { reached=YES; break; }
        AXUIElementRef x=element(node);
        NSString *r=string_attr(x,kAXRoleAttribute);
        if (!r.length || blocked_node(x,r,string_attr(x,kAXSubroleAttribute)) || true_attr(x,CFSTR("AXHidden"))) return NO;
        inWeb=inWeb || [r isEqualToString:@"AXWebArea"] || [r isEqualToString:@"AXDocument"];
        inToolbar=inToolbar || [r isEqualToString:@"AXToolbar"];
        if ([r isEqualToString:@"AXScrollArea"] || [r isEqualToString:@"AXWebArea"]) {
            CGRect rect;
            if (frame(x,&rect)) clip=CGRectIntersection(clip,rect);
            else if ([r isEqualToString:@"AXScrollArea"]) return NO;
        }
        id parent=attr(x,kAXParentAttribute,NULL);
        if (!ax_element(parent) || same(node,parent)) return NO;
        node=parent;
    }
    return reached && inWeb==c.webContent && (inToolbar && !inWeb)==c.browserChrome && !CGRectIsNull(clip) && eligible(e,role,clip);
}

uint32_t actwire_mac_ax_hint_tick(void) {
    if (!hinted.count) return 0;
    NSRunningApplication *now=NSWorkspace.sharedWorkspace.frontmostApplication;
    if (CFAbsoluteTimeGetCurrent()>=hintExpiry || !same_process(now,hintApp) || !AXIsProcessTrusted()) {
        actwire_mac_ax_hint_hide(); return 0;
    }
    if (CFAbsoluteTimeGetCurrent()>=nextHintCheck) {
        nextHintCheck=CFAbsoluteTimeGetCurrent()+0.6;
        id current=current_window(now);
        CGRect r;
        ActwireCandidate *first=hinted.firstObject;
        if (!same(current,hintWindow) || !frame(element(first.element),&r) || !close_rect(r,first.bounds)) {
            actwire_mac_ax_hint_hide(); return 0;
        }
    }
    return (uint32_t)hinted.count;
}

uint64_t actwire_mac_ax_hint_target(uint32_t number) {
    @autoreleasepool {
        fresh=nil;
        if (!number || number>hinted.count || !actwire_mac_ax_hint_tick()) return 0;
        NSRunningApplication *now=NSWorkspace.sharedWorkspace.frontmostApplication;
        if (!same_app(now) || !same_process(now,hintApp)) return 0;
        id window=current_window(now);
        if (!same(window,hintWindow) || (armedWindow && !same(window,armedWindow))) return 0;
        ActwireCandidate *c=hinted[number-1];
        if (!current_hint(c,window)) return 0;
        armedWindow=window; fresh=@[c];
        // For fixture postconditions, only a fresh complete fixture observation
        // can locate the receipt; preserve it when pinning this numbered target.
        if ([armedApp.bundleIdentifier isEqualToString:@"io.github.pylotlight.actwire.commandtest"]) {
            id retained=c.element;
            if (observe(NO,NO)!=1) return 0;
            BOOL found=NO;
            for (ActwireCandidate *item in fresh) if (same(item.element,retained) && [item.label isEqualToString:c.label]) { found=YES; break; }
            if (!found) { fresh=nil; return 0; }
            fresh=@[c];
        }
        return 1;
    }
}
uint32_t actwire_mac_ax_propose(uint64_t candidateID, uint8_t *out, size_t cap) {
    @autoreleasepool {
        proposed = nil;
        if (!candidateID || candidateID > fresh.count || !same_app(NSWorkspace.sharedWorkspace.frontmostApplication)) { fresh = nil; return 0; }
        ActwireCandidate *c = fresh[(NSUInteger)candidateID-1];
        fresh = nil;
        NSString *app = label_text(armedApp.localizedName ?: armedApp.bundleIdentifier);
        if ([c.label lengthOfBytesUsingEncoding:NSUTF8StringEncoding] + [app lengthOfBytesUsingEncoding:NSUTF8StringEncoding] > 100) return 0;
        NSString *text = [NSString stringWithFormat:@"Press “%@” in %@?",c.label,app];
        uint32_t n = write_text(text,out,cap);
        if (!n) return 0;
        proposed = c; expires = CFAbsoluteTimeGetCurrent()+20;
        // The actual press will flash the newly revalidated target again.
        CGRect r; if (frame(element(c.element),&r) && on_screen(r)) flash_target(r,YES);
        return n;
    }
}
// Only recognised, harmless native app-specific commands auto-dispatch.
static NSString *fixture_value(void) {
    if (!fixtureReceipt) return nil;
    NSString *value=string_attr(element(fixtureReceipt),kAXValueAttribute);
    if (![value hasPrefix:@"Step "]) value=string_attr(element(fixtureReceipt),kAXTitleAttribute);
    return [value hasPrefix:@"Step "] ? value : nil;
}
static bool fixture_app(void) {
    NSURL *expected = [[NSBundle.mainBundle.bundleURL URLByAppendingPathComponent:@"Contents/Helpers" isDirectory:YES]
        URLByAppendingPathComponent:@"Actwire Command Test.app" isDirectory:YES];
    return [armedApp.bundleIdentifier isEqualToString:@"io.github.pylotlight.actwire.commandtest"] &&
        [armedApp.bundleURL.URLByResolvingSymlinksInPath.path isEqualToString:expected.URLByResolvingSymlinksInPath.path];
}
uint32_t actwire_mac_ax_fixture(void) {
    return fixture_app() && same_app(NSWorkspace.sharedWorkspace.frontmostApplication) ? 1 : 0;
}
uint32_t actwire_mac_ax_auto_eligible(void) {
    if (!proposed || ![proposed.role isEqualToString:@"AXButton"] || !same_app(NSWorkspace.sharedWorkspace.frontmostApplication)) return 0;
    if (browser_app(armedApp)) {
        // Only the browser's native toolbar navigation can act directly.
        // Web page controls (including ARIA toolbars) always require a proposal.
        if (!proposed.browserChrome || proposed.webContent) return 0;
        return [@[@"back",@"go back",@"forward",@"go forward",@"new tab",@"open a new tab"] containsObject:proposed.label.lowercaseString] ? 1 : 0;
    }
    if (fixture_app()) return [@[@"Next",@"Previous",@"Show status"] containsObject:proposed.label] ? 1 : 0;
    if ([armedApp.bundleIdentifier isEqualToString:@"com.apple.calculator"] &&
        [armedApp.bundleURL.URLByResolvingSymlinksInPath.path isEqualToString:@"/System/Applications/Calculator.app"])
        return [@[@"0",@"1",@"2",@"3",@"4",@"5",@"6",@"7",@"8",@"9",@"=",
                  @"+",@"−",@"×",@"÷",@"Clear",@"All Clear",@"Decimal Point"] containsObject:proposed.label] ? 1 : 0;
    return 0;
}
// After a new complete snapshot and new Blood decision. Never use stale ids or
// replace the original element with a same-labelled but different element.
uint32_t actwire_mac_ax_press(uint64_t candidateID) {
    @autoreleasepool {
        ActwireCandidate *c = candidateID && candidateID <= fresh.count ? fresh[(NSUInteger)candidateID-1] : nil;
        ActwireCandidate *original = proposed;
        bool valid = AXIsProcessTrusted() && original && c && CFAbsoluteTimeGetCurrent() < expires &&
            same_app(NSWorkspace.sharedWorkspace.frontmostApplication) &&
            same(original.element,c.element) && [original.label isEqualToString:c.label] &&
            [original.role isEqualToString:c.role] && original.webContent==c.webContent && original.browserChrome==c.browserChrome;
        if (valid) {
            AXUIElementRef app = AXUIElementCreateApplication(armedApp.processIdentifier);
            id win = app ? attr(app,kAXFocusedWindowAttribute,NULL) : nil; if (app) CFRelease(app);
            CGRect clip; AXUIElementRef e = element(c.element);
            valid = same(win,armedWindow) && frame(element(win),&clip) &&
                eligible(e,c.role,clip) && [control_label(e) isEqualToString:c.label] &&
                !blocked_node(e,c.role,string_attr(e,kAXSubroleAttribute)) &&
                same_app(NSWorkspace.sharedWorkspace.frontmostApplication);
            if (valid) {
                CGRect targetFrame;
                BOOL hasFrame=frame(e,&targetFrame) && on_screen(targetFrame);
                NSString *before = fixture_app() ? fixture_value() : nil;
                AXError error = AXUIElementPerformAction(e,kAXPressAction);
                actwire_mac_ax_hint_hide();
                NSString *after = nil;
                if (before.length) {
                    // Bounded receipt check only, never reissue AXPress. A target
                    // may complete AppKit delivery just after an AX IPC timeout.
                    for (int i=0;i<3;i++) {
                        after=fixture_value();
                        if (after.length && ![before isEqualToString:after]) break;
                        if (i<2) { struct timespec settle={0,40000000}; nanosleep(&settle,NULL); }
                    }
                }
                // AX may return CannotComplete even after AppKit delivered the
                // click. A changed receipt explicitly naming the action wins.
                NSString *receipt = [NSString stringWithFormat:@"%@ received", c.label];
                BOOL observed = before.length && after.length && ![before isEqualToString:after] && [after containsString:receipt];
                // Keep only the pinned app/window for a verified fixture queue.
                // The next step still needs a complete fresh tree and proposal.
                if (hasFrame) flash_target(targetFrame, !observed && error!=kAXErrorSuccess);
                if (observed) { fresh=nil; proposed=nil; expires=0; fixtureReceipt=nil; return 4; }
                actwire_mac_ax_clear();
                return error == kAXErrorSuccess ? 1 : 3;
            }
        }
        actwire_mac_ax_clear(); return 2;
    }
}


// Same clock domain as upstream Blood UI HostEvent.t_ns (mach_absolute_time).
// A confirmation event must have been generated after the proposal was shown.
uint64_t actwire_mac_event_time(void) {
    mach_timebase_info_data_t tb = {0,0};
    if (mach_timebase_info(&tb) != KERN_SUCCESS || tb.denom == 0) return 0;
    return (uint64_t)(((__uint128_t)mach_absolute_time() * tb.numer) / tb.denom);
}

// Typed, finite app launch adapter. No shell, arbitrary paths, or automation
// privileges. Both proposal and confirmation resolve the installed bundle again.
static NSURL *launch_url(uint32_t id) {
    NSString *bundle = nil;
    switch (id) {
        case 1: bundle = @"com.apple.calculator"; break;
        case 2: bundle = @"com.apple.TextEdit"; break;
        case 3: bundle = @"com.apple.finder"; break;
        case 4: bundle = @"com.apple.Notes"; break;
        case 5: bundle = @"com.apple.Preview"; break;
        case 6: {
            NSURL *url = [[NSBundle.mainBundle.bundleURL URLByAppendingPathComponent:@"Contents/Helpers" isDirectory:YES] URLByAppendingPathComponent:@"Actwire Command Test.app" isDirectory:YES];
            return [[[NSBundle bundleWithURL:url] bundleIdentifier] isEqualToString:@"io.github.pylotlight.actwire.commandtest"] && [NSFileManager.defaultManager fileExistsAtPath:url.path] ? url : nil;
        }
        default: return nil;
    }
    NSURL *url = [NSWorkspace.sharedWorkspace URLForApplicationWithBundleIdentifier:bundle];
    NSString *path = url.URLByResolvingSymlinksInPath.path;
    BOOL systemApp = [path hasPrefix:@"/System/Applications/"] || [path hasPrefix:@"/System/Library/CoreServices/"];
    return url && systemApp && [[[NSBundle bundleWithURL:url] bundleIdentifier] isEqualToString:bundle] ? url : nil;
}
uint32_t actwire_mac_app_available(uint32_t id) {
    @autoreleasepool { return launch_url(id) ? 1 : 0; }
}
uint32_t actwire_mac_app_launch(uint32_t id) {
    @autoreleasepool {
        NSURL *url = launch_url(id);
        return url && [NSWorkspace.sharedWorkspace openURL:url] ? 1 : 0;
    }
}
