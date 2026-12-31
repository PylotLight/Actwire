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
static const NSUInteger maxNodes = 400;
static const NSUInteger maxDepth = 40;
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
    for (NSString *part in @[@"safari", @"chrome", @"chromium", @"firefox", @"brave", @"opera", @"vivaldi", @"browser", @"surffish", @"microsoft.edgemac", @"thebrowsercompany", @"safari", @"mail", @"message", @"signal", @"telegram", @"whatsapp", @"discord", @"slack", @"teams", @"zoom", @"bank", @"finance", @"wallet", @"payment", @"paypal", @"shop", @"amazon", @"commerce", @"terminal", @"iterm", @"dropfish", @"kitty", @"alacritty", @"wezterm"]) if ([b containsString:part]) return true;
    return false;
}
static bool same_app(NSRunningApplication *now) {
    return !protected_app(now) && armedApp && !armedApp.terminated &&
        now.processIdentifier == armedApp.processIdentifier &&
        [now.bundleIdentifier isEqualToString:armedApp.bundleIdentifier] &&
        now.launchDate && armedApp.launchDate && [now.launchDate isEqual:armedApp.launchDate];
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
    return [@[@"AXButton", @"AXCheckBox", @"AXRadioButton", @"AXLink", @"AXTab", @"AXMenuButton", @"AXPopUpButton"] containsObject:r ?: @""];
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
static BOOL walk(id node, CGRect clip, NSUInteger depth, CFMutableSetRef seen, NSMutableArray<ActwireCandidate *> *items) {
    if (!ax_element(node) || depth >= maxDepth || CFSetGetCount(seen) >= maxNodes || CFAbsoluteTimeGetCurrent() >= deadline) return NO;
    if (CFSetContainsValue(seen,(__bridge CFTypeRef)node)) return YES;
    CFSetAddValue(seen,(__bridge CFTypeRef)node);
    AXUIElementRef e = element(node);
    NSString *role = string_attr(e,kAXRoleAttribute);
    if (!role.length) return NO;
    NSString *subrole = string_attr(e,kAXSubroleAttribute);
    if (blocked_node(e,role,subrole)) return NO;
    if ([armedApp.bundleIdentifier isEqualToString:@"io.github.pylotlight.actwire.commandtest"] &&
        [role isEqualToString:@"AXStaticText"] &&
        [string_attr(e,kAXIdentifierAttribute) isEqualToString:@"ActwireReceipt"]) fixtureReceipt = node;
    if (true_attr(e,CFSTR("AXHidden"))) return YES;
    id enabled = attr(e,kAXEnabledAttribute,NULL);
    if ([enabled isKindOfClass:NSNumber.class] && ![enabled boolValue]) return YES;
    if ([role isEqualToString:@"AXScrollArea"]) {
        CGRect r; if (!frame(e,&r)) return NO;
        clip = CGRectIntersection(clip,r);
        if (CGRectIsNull(clip) || CGRectIsEmpty(clip)) return YES;
    }
    if (eligible(e,role,clip)) {
        NSString *label = control_label(e);
        if (label.length && !sensitive_text(label)) {
            if ([label lengthOfBytesUsingEncoding:NSUTF8StringEncoding] > 256 || items.count >= maxCandidates) return NO;
            ActwireCandidate *c = [ActwireCandidate new]; c.element = node; c.label = label; c.role = role; [items addObject:c];
        }
    }
    AXError err = kAXErrorSuccess;
    id children = attr(e,kAXChildrenAttribute,&err);
    if (err != kAXErrorSuccess && err != kAXErrorNoValue && err != kAXErrorAttributeUnsupported) return NO;
    if (children && ![children isKindOfClass:NSArray.class]) return NO;
    // Reject rather than silently use a prefix: unseen labels may be duplicates.
    if ([children count] > maxNodes) return NO;
    for (id child in children) if (!walk(child,clip,depth+1,seen,items)) return NO;
    return CFAbsoluteTimeGetCurrent() < deadline;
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
// 1 complete snapshot; 2 no permission; 3 foreground changed or prohibited;
// 4 no suitable window; 5 incomplete/unsafe/too-large tree.
uint32_t actwire_mac_ax_snapshot(uint8_t *out, size_t cap, uint32_t *length) {
    @autoreleasepool {
        *length = 0; fresh = nil; fixtureReceipt = nil;
        if (!AXIsProcessTrusted()) return 2;
        NSRunningApplication *now = NSWorkspace.sharedWorkspace.frontmostApplication;
        if (!same_app(now)) return 3;
        AXUIElementRef system = AXUIElementCreateSystemWide();
        if (system) { (void)AXUIElementSetMessagingTimeout(system,0.08f); CFRelease(system); }
        AXUIElementRef app = AXUIElementCreateApplication(now.processIdentifier);
        if (!app) return 4;
        (void)AXUIElementSetMessagingTimeout(app,0.08f);
        deadline = CFAbsoluteTimeGetCurrent()+1.8;
        id window = attr(app,kAXFocusedWindowAttribute,NULL);
        CFRelease(app);
        if (!ax_element(window)) return 4;
        if (armedWindow && !same(armedWindow,window)) return 3;
        AXUIElementRef w = element(window);
        NSString *sub = string_attr(w,kAXSubroleAttribute);
        NSString *title = string_attr(w,kAXTitleAttribute);
        CGRect clip;
        if (![sub isEqualToString:@"AXStandardWindow"] || blocked_node(w,@"AXWindow",sub) ||
            true_attr(w,kAXMinimizedAttribute) || sensitive_text(title ?: @"") || !frame(w,&clip)) return 4;
        NSMutableArray *items = [NSMutableArray array];
        CFMutableSetRef seen = CFSetCreateMutable(kCFAllocatorDefault,0,&kCFTypeSetCallBacks);
        if (!seen) return 5;
        BOOL complete = walk(window,clip,0,seen,items);
        CFRelease(seen);
        if (!complete || !same_app(NSWorkspace.sharedWorkspace.frontmostApplication)) return 5;
        NSMutableString *rows = [NSMutableString string];
        for (NSUInteger i=0;i<items.count;i++) [rows appendFormat:@"%lu\t%@\n",(unsigned long)(i+1),((ActwireCandidate *)items[i]).label];
        NSUInteger size = [rows lengthOfBytesUsingEncoding:NSUTF8StringEncoding];
        if (size > cap || size > maxBytes) return 5;
        *length = write_text(rows,out,cap);
        armedWindow = window; fresh = [items copy];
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
        if ([c.label lengthOfBytesUsingEncoding:NSUTF8StringEncoding] + [app lengthOfBytesUsingEncoding:NSUTF8StringEncoding] > 64) return 0;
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
            [original.role isEqualToString:c.role];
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
