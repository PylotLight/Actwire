// A native, harmless Accessibility fixture with real NSButton controls and a
// visible counter postcondition. No network, microphone, or special permissions.
#import <AppKit/AppKit.h>

@interface Fixture : NSObject <NSApplicationDelegate>
@property(nonatomic,strong) NSWindow *window;
@property(nonatomic,strong) NSTextField *counterLabel;
@property(nonatomic,assign) NSInteger step;
@property(nonatomic,assign) NSInteger receipt;
@end
@implementation Fixture
- (void)update:(NSString *)action {
    self.receipt++;
    self.counterLabel.stringValue = [NSString stringWithFormat:@"Step %ld · %@ (#%ld)", (long)self.step, action, (long)self.receipt];
    [self.counterLabel setAccessibilityValue:self.counterLabel.stringValue];
}
- (void)next:(id)sender { (void)sender; self.step++; [self update:@"Next received"]; }
- (void)previous:(id)sender { (void)sender; if (self.step > 0) self.step--; [self update:@"Previous received"]; }
- (void)status:(id)sender { (void)sender; [self update:@"Show status received"]; }
- (void)applicationDidFinishLaunching:(NSNotification *)notification {
    (void)notification;
    self.window = [[NSWindow alloc] initWithContentRect:NSMakeRect(0,0,560,300)
        styleMask:NSWindowStyleMaskTitled|NSWindowStyleMaskClosable|NSWindowStyleMaskMiniaturizable
        backing:NSBackingStoreBuffered defer:NO];
    self.window.title = @"Actwire Command Test"; self.window.releasedWhenClosed = NO;
    NSView *view = self.window.contentView;
    NSTextField *title = [NSTextField labelWithString:@"Test an actual accessibility action"];
    title.font = [NSFont boldSystemFontOfSize:21]; title.frame = NSMakeRect(24,244,512,32); [view addSubview:title];
    NSTextField *instruction = [NSTextField labelWithString:@"Start listening once. Say Click Next, pause, then Click Previous."];
    instruction.font = [NSFont systemFontOfSize:14]; instruction.frame = NSMakeRect(24,210,512,24); [view addSubview:instruction];
    self.counterLabel = [NSTextField labelWithString:@"Step 0 · no action received"];
    [self.counterLabel setAccessibilityIdentifier:@"ActwireReceipt"];
    [self.counterLabel setAccessibilityValue:self.counterLabel.stringValue];
    self.counterLabel.font = [NSFont monospacedDigitSystemFontOfSize:24 weight:NSFontWeightSemibold];
    self.counterLabel.frame = NSMakeRect(24,146,512,38); [view addSubview:self.counterLabel];
    NSArray<NSString *> *labels = @[@"Previous",@"Next",@"Show status"];
    SEL selectors[] = {@selector(previous:),@selector(next:),@selector(status:)};
    for (NSUInteger i=0;i<labels.count;i++) {
        NSButton *button = [NSButton buttonWithTitle:labels[i] target:self action:selectors[i]];
        [button setAccessibilityLabel:labels[i]]; button.frame = NSMakeRect(24 + 176*i,78,160,36); [view addSubview:button];
    }
    NSTextField *note = [NSTextField labelWithString:@"The counter changes only if a real button activation occurs."];
    note.textColor = NSColor.secondaryLabelColor; note.frame = NSMakeRect(24,28,512,24); [view addSubview:note];
    [self.window center]; [self.window makeKeyAndOrderFront:nil]; [NSApp activateIgnoringOtherApps:YES];
}
- (BOOL)applicationShouldTerminateAfterLastWindowClosed:(NSApplication *)app { (void)app; return YES; }
@end

int main(void) {
    @autoreleasepool {
        NSApplication *app = NSApplication.sharedApplication;
        [app setActivationPolicy:NSApplicationActivationPolicyRegular];
        __attribute__((objc_precise_lifetime)) Fixture *fixture = [Fixture new];
        app.delegate = fixture;
        [app run];
    }
    return 0;
}
