#import <Foundation/Foundation.h>
#import <MediaPlayer/MediaPlayer.h>

typedef void (*CommandHandler)(int command, int64_t value);
enum { Play = 1, Pause, Toggle, Next, Previous, Seek };

// 所有注册、撤销和播放信息更新都在主队列串行处理
static NSMutableDictionary<NSNumber *, id> *targets;
static NSArray<MPRemoteCommand *> *commands;

static void bindCommands(CommandHandler handler) {
    if (targets) return;
    MPRemoteCommandCenter *center = MPRemoteCommandCenter.sharedCommandCenter;
    commands = @[center.playCommand, center.pauseCommand, center.togglePlayPauseCommand,
                 center.nextTrackCommand, center.previousTrackCommand, center.changePlaybackPositionCommand];
    targets = [NSMutableDictionary dictionary];
    for (int command = Play; command <= Seek; command++) {
        MPRemoteCommand *remote = commands[command - 1];
        remote.enabled = YES;
        targets[@(command)] = [remote addTargetWithHandler:^MPRemoteCommandHandlerStatus(MPRemoteCommandEvent *event) {
            int64_t value = 0;
            if (command == Seek) {
                value = (int64_t)(((MPChangePlaybackPositionCommandEvent *)event).positionTime * 1000);
            }
            handler(command, value);
            return MPRemoteCommandHandlerStatusSuccess;
        }];
    }
}

void media_clear(void) {
    dispatch_async(dispatch_get_main_queue(), ^{
        if (!targets) return;
        for (NSNumber *key in targets) {
            MPRemoteCommand *remote = commands[key.intValue - 1];
            [remote removeTarget:targets[key]];
            remote.enabled = NO;
        }
        targets = nil;
        commands = nil;
        MPNowPlayingInfoCenter.defaultCenter.playbackState = MPNowPlayingPlaybackStateStopped;
        MPNowPlayingInfoCenter.defaultCenter.nowPlayingInfo = nil;
    });
}

void media_update(CommandHandler handler, const char *title, const char *artist,
                  int64_t position, int64_t duration, int playing) {
    @autoreleasepool {
        NSString *song = [NSString stringWithUTF8String:title] ?: @"";
        NSString *singer = [NSString stringWithUTF8String:artist] ?: @"";
        dispatch_async(dispatch_get_main_queue(), ^{
            bindCommands(handler);
            MPNowPlayingInfoCenter *center = MPNowPlayingInfoCenter.defaultCenter;
            center.nowPlayingInfo = @{
                MPMediaItemPropertyTitle: song,
                MPMediaItemPropertyArtist: singer,
                MPMediaItemPropertyPlaybackDuration: @(duration / 1000.0),
                MPNowPlayingInfoPropertyElapsedPlaybackTime: @(position / 1000.0),
                MPNowPlayingInfoPropertyPlaybackRate: @(playing ? 1.0 : 0.0)
            };
            center.playbackState = playing ? MPNowPlayingPlaybackStatePlaying : MPNowPlayingPlaybackStatePaused;
        });
    }
}
