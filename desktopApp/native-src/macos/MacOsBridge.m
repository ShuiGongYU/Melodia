#import <AppKit/AppKit.h>
#import <Foundation/Foundation.h>
#import <MediaPlayer/MediaPlayer.h>

typedef void (*CommandHandler)(int command, int64_t value);
typedef void (*ThemeHandler)(void);

// 与 MacOsBridge.kt 中 MacOsMediaCommand 保持一致
enum {
    CMD_PLAY = 1,
    CMD_PAUSE = 2,
    CMD_TOGGLE = 3,
    CMD_NEXT = 4,
    CMD_PREVIOUS = 5,
    CMD_SEEK = 6
};

static const NSUInteger kMaxArtworkBytes = 10 * 1024 * 1024;

// 媒体中心与主题通知状态均在主队列串行访问
static NSMutableDictionary<NSNumber *, id> *targets = nil;
static NSArray<MPRemoteCommand *> *commands = nil;
static NSString *currentArtworkUrl = nil;
static MPMediaItemArtwork *currentArtwork = nil;
static NSURLSessionDataTask *artworkTask = nil;
static uint64_t artworkGeneration = 0;

static id themeObserver = nil;
static ThemeHandler currentThemeHandler = NULL;

static NSURLSession *artworkSession(void) {
    static NSURLSession *session = nil;
    static dispatch_once_t onceToken;
    dispatch_once(&onceToken, ^{
        NSURLSessionConfiguration *config = [NSURLSessionConfiguration ephemeralSessionConfiguration];
        config.timeoutIntervalForRequest = 10.0;
        config.timeoutIntervalForResource = 15.0;
        config.URLCache = nil;
        session = [NSURLSession sessionWithConfiguration:config];
    });
    return session;
}

static void bindCommands(CommandHandler handler) {
    if (targets || !handler) return;
    MPRemoteCommandCenter *center = MPRemoteCommandCenter.sharedCommandCenter;
    commands = @[
        center.playCommand,
        center.pauseCommand,
        center.togglePlayPauseCommand,
        center.nextTrackCommand,
        center.previousTrackCommand,
        center.changePlaybackPositionCommand
    ];
    targets = [NSMutableDictionary dictionary];
    for (int command = CMD_PLAY; command <= CMD_SEEK; command++) {
        MPRemoteCommand *remote = commands[command - 1];
        remote.enabled = YES;
        targets[@(command)] = [remote addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent *event) {
            int64_t value = 0;
            if (command == CMD_SEEK) {
                value = (int64_t)(((MPChangePlaybackPositionCommandEvent *)event).positionTime * 1000);
            }
            handler(command, value);
            return MPRemoteCommandHandlerStatusSuccess;
        }];
    }
}

static void applyArtwork(NSData *data, uint64_t generation) {
    if (!data || data.length == 0 || data.length > kMaxArtworkBytes) return;
    NSImage *image = [[NSImage alloc] initWithData:data];
    if (!image || image.size.width <= 0 || image.size.height <= 0) return;
    CGSize bounds = image.size;
    MPMediaItemArtwork *artwork = [[MPMediaItemArtwork alloc] initWithBoundsSize:bounds
        requestHandler:^NSImage * _Nonnull(__unused CGSize size) {
            return image;
        }];
    dispatch_async(dispatch_get_main_queue(), ^{
        if (generation != artworkGeneration || !targets) return;
        currentArtwork = artwork;
        NSMutableDictionary *info = [MPNowPlayingInfoCenter.defaultCenter.nowPlayingInfo mutableCopy];
        if (info) {
            info[MPMediaItemPropertyArtwork] = artwork;
            MPNowPlayingInfoCenter.defaultCenter.nowPlayingInfo = info;
        }
    });
}

static void loadArtworkAsync(NSString *urlString) {
    [artworkTask cancel];
    artworkTask = nil;
    artworkGeneration++;
    currentArtwork = nil;
    currentArtworkUrl = [urlString copy];
    if (urlString.length == 0) return;

    uint64_t generation = artworkGeneration;
    NSURL *url = [urlString hasPrefix:@"/"] ? [NSURL fileURLWithPath:urlString] : [NSURL URLWithString:urlString];
    if (!url) return;

    if (url.isFileURL) {
        dispatch_async(dispatch_get_global_queue(QOS_CLASS_UTILITY, 0), ^{
            NSData *data = [NSData dataWithContentsOfURL:url options:NSDataReadingMappedIfSafe error:nil];
            applyArtwork(data, generation);
        });
        return;
    }

    NSString *scheme = url.scheme.lowercaseString;
    if (![scheme isEqualToString:@"http"] && ![scheme isEqualToString:@"https"]) return;

    NSURLSessionDataTask *task = [artworkSession() dataTaskWithURL:url
        completionHandler:^(NSData *data, NSURLResponse *response, NSError *error) {
            if (error || !data) return;
            if ([response isKindOfClass:[NSHTTPURLResponse class]] && ((NSHTTPURLResponse *)response).statusCode >= 400) {
                return;
            }
            applyArtwork(data, generation);
        }];
    artworkTask = task;
    [task resume];
}

void media_clear(void) {
    dispatch_async(dispatch_get_main_queue(), ^{
        [artworkTask cancel];
        artworkTask = nil;
        artworkGeneration++;
        currentArtworkUrl = nil;
        currentArtwork = nil;
        if (targets) {
            for (NSNumber *key in targets) {
                MPRemoteCommand *remote = commands[key.intValue - 1];
                [remote removeTarget:targets[key]];
                remote.enabled = NO;
            }
            targets = nil;
            commands = nil;
        }
        MPNowPlayingInfoCenter.defaultCenter.playbackState = MPNowPlayingPlaybackStateStopped;
        MPNowPlayingInfoCenter.defaultCenter.nowPlayingInfo = nil;
    });
}

void media_update(CommandHandler handler, const char *title, const char *artist,
                  const char *artwork, int64_t position, int64_t duration, int playing) {
    @autoreleasepool {
        NSString *song = title ? ([NSString stringWithUTF8String:title] ?: @"") : @"";
        NSString *singer = artist ? ([NSString stringWithUTF8String:artist] ?: @"") : @"";
        NSString *cover = artwork ? ([NSString stringWithUTF8String:artwork] ?: @"") : @"";
        dispatch_async(dispatch_get_main_queue(), ^{
            bindCommands(handler);
            if (!currentArtworkUrl || ![currentArtworkUrl isEqualToString:cover]) {
                loadArtworkAsync(cover);
            }
            NSMutableDictionary *info = [@{
                MPMediaItemPropertyTitle: song,
                MPMediaItemPropertyArtist: singer,
                MPMediaItemPropertyPlaybackDuration: @(duration > 0 ? duration / 1000.0 : 0.0),
                MPNowPlayingInfoPropertyElapsedPlaybackTime: @(position > 0 ? position / 1000.0 : 0.0),
                MPNowPlayingInfoPropertyPlaybackRate: @(playing ? 1.0 : 0.0)
            } mutableCopy];
            if (currentArtwork) {
                info[MPMediaItemPropertyArtwork] = currentArtwork;
            }
            MPNowPlayingInfoCenter *center = MPNowPlayingInfoCenter.defaultCenter;
            center.nowPlayingInfo = info;
            center.playbackState = playing ? MPNowPlayingPlaybackStatePlaying : MPNowPlayingPlaybackStatePaused;
        });
    }
}

void theme_observe(ThemeHandler handler) {
    dispatch_async(dispatch_get_main_queue(), ^{
        NSDistributedNotificationCenter *center = [NSDistributedNotificationCenter defaultCenter];
        if (themeObserver) {
            [center removeObserver:themeObserver];
            themeObserver = nil;
        }
        currentThemeHandler = handler;
        if (!handler) return;
        themeObserver = [center addObserverForName:@"AppleInterfaceThemeChangedNotification"
                                            object:nil
                                             queue:[NSOperationQueue mainQueue]
                                        usingBlock:^(__unused NSNotification *note) {
            ThemeHandler cb = currentThemeHandler;
            if (cb) cb();
        }];
    });
}

void theme_unobserve(void) {
    dispatch_async(dispatch_get_main_queue(), ^{
        currentThemeHandler = NULL;
        if (themeObserver) {
            [[NSDistributedNotificationCenter defaultCenter] removeObserver:themeObserver];
            themeObserver = nil;
        }
    });
}
