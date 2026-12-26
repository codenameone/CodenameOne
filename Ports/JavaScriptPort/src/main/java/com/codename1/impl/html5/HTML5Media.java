/*
 * Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
 * DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation.  Codename One designates this
 * particular file as subject to the "Classpath" exception as provided
 * by Oracle in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 *
 * Please contact Codename One through http://www.codenameone.com/ if you
 * need additional information or have any questions.
 */

package com.codename1.impl.html5;

import static com.codename1.impl.html5.HTML5Implementation._log;
import com.codename1.impl.html5.JSOImplementations.HTMLMediaElement;
import com.codename1.impl.html5.JSOImplementations.HTMLVideoElement;
import com.codename1.io.Log;
import com.codename1.io.Util;
import com.codename1.media.AbstractMedia;
import com.codename1.media.AsyncMedia;
import com.codename1.media.Media;
import com.codename1.ui.Button;
import com.codename1.ui.CN;
import com.codename1.ui.Component;
import com.codename1.ui.Display;
import com.codename1.ui.FontImage;
import com.codename1.ui.Sheet;
import com.codename1.ui.events.ActionEvent;
import com.codename1.ui.events.ActionListener;
import com.codename1.ui.events.MessageEvent;
import com.codename1.ui.events.MessageEvent.PromptPromise;
import com.codename1.ui.layouts.BoxLayout;
import com.codename1.ui.layouts.FlowLayout;
import com.codename1.ui.util.EventDispatcher;
import com.codename1.util.AsyncResource;
import com.codename1.util.AsyncResult;
import com.codename1.util.SuccessCallback;
import java.util.ArrayList;
import java.util.List;
import com.codename1.html5.js.browser.Window;
import com.codename1.html5.js.dom.Event;
import com.codename1.html5.js.dom.EventListener;
import com.codename1.html5.js.dom.HTMLElement;

public class HTML5Media extends AbstractMedia {
    public static boolean microphoneActive;
    private HTMLMediaElement el;
    private final boolean isVideo;
   
    private MediaComponent component;
    private List<Runnable> completionHandlers;
    private StateInternal currentState = new StateInternal();
    private boolean pausePending;
    private int pendingTime=-1;

    private Sheet playMediaSheet;
    private final EventDispatcher stateListeners = new EventDispatcher();

    private PlayRequestInternal pendingPlayRequest;
    private PauseRequestInternal pendingPauseRequest;
    
    public HTML5Media(HTMLMediaElement el, boolean isVideo){
        this.el = el;
        this.el.setVolume(1.0);
        this.el.setMuted(false);
        this.el.setControls(true); // Default is to show controls
            // use setHideNativeControls to hide them.
        this.isVideo = isVideo;
        if (isVideo) {
            el.setAttribute("playsinline", "");
        }
        final EventListener onPlay = new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                final StateInternal newState = new StateInternal(currentState);
                newState.playing = true;
                newState.paused = false;
                new Thread(new Runnable(){
                    public void run() {
                        setState(newState);
                    }
                }).start();
                
            }
              
        };
        final EventListener onPause = new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                final StateInternal newState = new StateInternal(currentState);
                newState.playing = false;
                newState.paused = true;
                pausePending = false;
                new Thread(new Runnable(){
                    public void run() {
                        setState(newState);
                    }
                }).start();
                
            }
            
        };
        final EventListener onCanPlay = new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                final boolean seeking = (pendingTime > 0);
                if (seeking) {
                    HTML5Media.this.el.setCurrentTime(pendingTime/1000.0);
                    pendingTime = 0;
                }
                final StateInternal newState = new StateInternal(currentState);
                newState.canPlay = true;
                new Thread(new Runnable(){
                    public void run() {
                        if (seeking) {
                            waitWhileSeeking(5000);
                        }
                        setState(newState);
                    }
                }).start();
            }
            
        };
        final EventListener onError = new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                if (HTML5Media.this.el == null) {
                    return;
                }
                
                final JSOImplementations.MediaError error = HTML5Media.this.el.getError();
                final String errorMessage = error == null ? "" : error.getMessage();
                final int code = error == null ? 0 : error.getCode();
                new Thread(new Runnable(){
                    public void run() {
                        fireMediaError(createMediaException(errorMessage, code));
                    }
                }).start();
                
            }
            
        };
        final EventListener onEnd = new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                if (!currentState.paused) {
                    final StateInternal newState = new StateInternal(currentState);
                    newState.playing = false;
                    newState.paused = true;
                    new Thread(new Runnable(){
                        public void run() {
                            setState(newState);
                        }
                    }).start();
                }
                
            }
            
        };
        
        initState();
        this.el.addEventListener("play", onPlay);
        this.el.addEventListener("pause", onPause);
        this.el.addEventListener("canplay", onCanPlay);
        this.el.addEventListener("error", onError);
        this.el.addEventListener("ended", onEnd);
        
        HTML5Implementation.getInstance().mediaPool().addCleanupListener(new HTML5MediaPool.CleanupListener(el) {
            @Override
            public void run(HTMLElement el) {
                el.removeEventListener("play", onPlay);
                el.removeEventListener("pause", onPause);
                el.removeEventListener("canplay", onCanPlay);
                el.removeEventListener("error", onError);
                el.removeEventListener("ended", onEnd);
            }
        });
    }
    
    private static MediaErrorType getMediaErrorType(int code) {
        switch (code) {
            case 1:
                return MediaErrorType.Aborted;
            case 2:
                return MediaErrorType.Network;
            case 3:
                return MediaErrorType.Decode;
            case 4:
                return MediaErrorType.SrcNotSupported;
            default:
                return MediaErrorType.Unknown;
                
        }
    }
    
    private static MediaException createMediaException(String message, int code) {
        return new MediaException(getMediaErrorType(code), message);
    }
    
    private void initState() {
        if (this.el == null) {
            return;
        }
        if (this.el.getReadyState() >= 3) {
            currentState.canPlay = true;
        }
        if (currentState.canPlay && el.getCurrentTime() > 0 && !el.isPaused() && !el.isEnded()) {
            currentState.playing = true;
            currentState.paused = false;
        }
    }
    
    private void fireStateChange(final StateInternal oldState, final StateInternal newState) {
        new Thread(new Runnable() {
            public void run() {
                stateListeners.fireActionEvent(new StateChangeEventInternal(HTML5Media.this, oldState, newState));
            }
        }).start();
    }
    
   
    
    private static class StateInternal {
        private boolean playing, paused, canPlay;
        
        StateInternal() {
            this(false, false, true);
        }
        
        StateInternal(boolean canPlay, boolean playing, boolean paused) {
            this.canPlay = canPlay;
            this.playing = playing;
            this.paused = paused;
        }
        
        StateInternal(StateInternal state) {
            this.canPlay = state.canPlay;
            this.playing = state.playing;
            this.paused = state.paused;
        }
        
        
    }
    
    private void setState(StateInternal state) {
        StateInternal oldState = new StateInternal(currentState);
        currentState = state;
        System.out.println("Setting state to "+state);
        fireStateChange(oldState, new StateInternal(state));
        if (state.playing && !oldState.playing) {
            fireMediaStateChange(AsyncMedia.State.Playing);
        } else if (state.paused && !oldState.paused) {
            fireMediaStateChange(AsyncMedia.State.Paused);
        }
        
    }
    
    private static class StateChangeEventInternal extends ActionEvent {
        private StateInternal oldState;
        private StateInternal newState;
        
        StateChangeEventInternal(Object source, StateInternal oldState, StateInternal newState) {
            super(source);
            this.oldState = oldState;
            this.newState = newState;
        }
        
    }
    

    public HTMLMediaElement getMediaElement() {
        return el;
    }
    
    public void addCompletionHandler(Runnable r) {
        if (this.el == null) {
            return;
        }
        if (completionHandlers == null) {
            completionHandlers = new ArrayList<Runnable>();
            final EventListener endedListener = new EventListener(){

                @Override
                public void handleEvent(Event evt) {
                    if (!currentState.paused) {
                        final StateInternal newState = new StateInternal(currentState);
                        newState.playing = false;
                        newState.paused = true;
                        new Thread(new Runnable(){
                            public void run() {
                                setState(newState);
                            }
                        }).start();
                    }
                    new Thread(){
                        public void run(){
                            Display.getInstance().callSerially(new Runnable() {
                                public void run() {
                                    List<Runnable> toRun = new ArrayList<Runnable>(completionHandlers);
                                    for (Runnable handler : toRun) {
                                        handler.run();
                                    }
                                }
                            });
                        }
                    }.start();
                }
                
            };
            el.addEventListener("ended", endedListener);
            HTML5Implementation.getInstance().mediaPool().addCleanupListener(new HTML5MediaPool.CleanupListener(el) {
                @Override
                public void run(HTMLElement theEl) {
                    theEl.removeEventListener("ended", endedListener);
                }
            });
        }
        completionHandlers.add(r);
    }
    
    public void removeCompletionHandler(Runnable r) {
        if (completionHandlers != null) {
            completionHandlers.remove(r);
        }
    }
    
    @Override
    public Component getVideoComponent() {
        if (component == null) {
            component = new MediaComponent();
        }
        return component;
    }

    /**
     * Calls play() on the page's own element and waits for the promise it answers with. The
     * promise can take as long as the network does, so only a thread made for it may call this.
     * @param el
     * @return null once the media plays, otherwise the name of the error, then a colon and its
     * message. NotAllowedError is the browser refusing to make a sound before the user has
     * interacted with the page.
     */
    // Bound in port.js: the element exists only on the main thread.
    private static native String playAndWait(HTMLMediaElement el);

    public PlayRequestInternal playAsyncInternal() {
        return playAsync(new PlayRequestInternal());
    }

    
    private class PlayRequestInternal extends AsyncResource<Media> {
        private boolean initiatedByUserPrompt;
        private boolean disallowed;

        @Override
        public void complete(Media value) {
            if (pendingPlayRequest == this) {
                pendingPlayRequest = null;
            }
            super.complete(value); //To change body of generated methods, choose Tools | Templates.
        }

        @Override
        public void error(Throwable t) {
            if (pendingPlayRequest == this) {
                pendingPlayRequest = null;
            }
            super.error(t); 
        }
        
        
        
        
    }
    
    @Override
    public String toString() {
        if (el == null) {
            return "HTML5Media(null)";
        }
        String src = el.getSrc();
        return "HTML5Media("+src+")";
    }
    
    
    
    private PlayRequestInternal startPlaying(final PlayRequestInternal out) {
        // play() answers with a promise, so a refusal is told from a failure.
        if (out.isDone()) {
            return out;
        }

        class StateChangeListener implements ActionListener {
            ActionListener<MediaErrorEvent> onError;
            @Override
            public void actionPerformed(ActionEvent t) {
                if (out.isDone()) {
                    stateListeners.removeListener(this);
                    if (onError != null) {
                        removeMediaErrorListener(onError);
                    }
                    return;
                }
                StateChangeEventInternal evt = (StateChangeEventInternal)t;
                if (evt.newState.playing) {
                    stateListeners.removeListener(this);
                    if (onError != null) {
                        removeMediaErrorListener(onError);
                    }
                    out.complete(HTML5Media.this);
                    return;
                }
            }

        };
        final StateChangeListener onStateChange = new StateChangeListener();
        final ActionListener<MediaErrorEvent> onError = new ActionListener<MediaErrorEvent>() {
            @Override
            public void actionPerformed(MediaErrorEvent t) {
                stateListeners.removeListener(onStateChange);
                removeMediaErrorListener(this);
                if (out.isDone()) {
                    return;
                }
                out.error(t.getMediaException());
            }
            
        };
        onStateChange.onError = onError;
        stateListeners.addListener(onStateChange);
        addMediaErrorListener(onError);
        if (!out.disallowed) {
            // This play request hasn't been disallowed yet
            // So we'll just go ahead and try to play the media.
            // If the browser blocks playback, as most modern browsers
            // do if playing media without a user interaction
            // then it will give us a not allowed error.
            // In that case we'll respond by prompting the user to play 
            // the media.
            _log("HTML5Media#startPlaying: Attempt to play media id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=false");
            attemptToPlay(out, onStateChange, onError, true);
        } else {
            HTML5Implementation impl = HTML5Implementation.getInstance();
            if (impl.isBacksideHookAvailable()) {
                _log("HTML5Media#startPlaying:Adding back-side hook for media. id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=true");
                impl.addBacksideHook(new HTML5Implementation.JSRunnable() {
                    @Override
                    public void run() {
                        attemptToPlay(out, onStateChange, onError, false);
                    }
                });
            } else {
                // We've already been disallowed once, and there are no backside hooks available
                // So we'll prompt the user to play the media, which should generate a backside
                // hook that we can use.
                _log("HTML5Media#startPlaying:Prompting user to play media because it has been disallowed once, and there are no back-side hooks available. id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=true");
                promptUserToPlayMedia(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent t) {
                        _log("HTML5Media#startPlaying:User confirmed playing media in prompt. id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=true");
                        stateListeners.removeListener(onStateChange);
                        removeMediaErrorListener(onError);
                        if (out.isDone()) {

                            return;
                        }
                        out.initiatedByUserPrompt = true;
                        playAsync(out);
                    }

                }, new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent t) {
                        _log("HTML5Media#startPlaying:Cancelled playing media at prompt. id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=true");
                        stateListeners.removeListener(onStateChange);
                        removeMediaErrorListener(onError);
                        if (out.isDone()) {
                            return;
                        }
                        
                        out.error(new MediaException(MediaErrorType.Aborted, "Play was aborted by the user"));
                    }

                });
            }
        }
        return out;
    }
    
    /**
     * Makes one attempt to play and settles the request with the page's answer.
     * @param mayPrompt whether a refusal by the browser may go on to ask the user
     */
    private void attemptToPlay(final PlayRequestInternal out, final ActionListener onStateChange,
            final ActionListener<MediaErrorEvent> onError, final boolean mayPrompt) {
        final HTMLMediaElement playing = el;
        if (playing == null) {
            stateListeners.removeListener(onStateChange);
            removeMediaErrorListener(onError);
            out.error(new IllegalStateException("Attempt to play media that has already been cleaned up"));
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = playAndWait(playing);
                if (error == null && !currentState.playing && !playing.isPaused()) {
                    // The answer can overtake the element's own play event.
                    StateInternal newState = new StateInternal(currentState);
                    newState.playing = true;
                    newState.paused = false;
                    setState(newState);
                }
                stateListeners.removeListener(onStateChange);
                removeMediaErrorListener(onError);
                if (out.isDone()) {
                    return;
                }
                if (error == null) {
                    out.complete(HTML5Media.this);
                } else if (!error.startsWith("NotAllowedError")) {
                    out.error(new MediaException(MediaErrorType.Unknown, error));
                } else if (mayPrompt && !out.initiatedByUserPrompt) {
                    out.disallowed = true;
                    playAsync(out);
                } else {
                    // The user already answered a prompt or has just touched the page, so
                    // asking again cannot help.
                    out.error(new MediaException(MediaErrorType.Aborted, "Media was blocked by the browser"));
                }
            }
        }).start();
    }

    private PlayRequestInternal playAsync(final PlayRequestInternal out) {
        if (out.isDone()) {
            return out;
        }
        if (!CN.isEdt()) {
            CN.callSerially(new Runnable() {
                public void run() {
                    playAsync(out);
                }
            });
            return out;
        }
        if (el == null) {
            out.error(new IllegalStateException("Attempt to playAsync() media that has already been cleaned up"));
            return out;
        }
        if (pendingPauseRequest != null) {
            pendingPauseRequest.ready(new SuccessCallback<Media>() {
                @Override
                public void onSucess(Media t) {
                    if (!out.isDone()) {
                        playAsync(out);
                    }
                }
            }).except(new SuccessCallback<Throwable>() {
                @Override
                public void onSucess(Throwable t) {
                    if (!out.isDone()) {
                        playAsync(out);
                    }
                }
            });
            pendingPauseRequest = null;
            pendingPlayRequest = out;
            return out;
        }
        if (pendingPlayRequest != null && pendingPlayRequest != out) {
            pendingPlayRequest.ready(new SuccessCallback<Media>() {
                @Override
                public void onSucess(Media t) {
                    if (!out.isDone()) {
                        out.complete(HTML5Media.this);
                    }
                }
            }).except(new SuccessCallback<Throwable>() {
                @Override
                public void onSucess(Throwable t) {
                    if (!out.isDone()) {
                        out.error(t);
                    }
                }
            });
            return out;
        }
        if (currentState.playing  && !pausePending) {
            // It's already playing
            // If there is a pause pending, then we'll flush this through
            // to override the pending pause as this should hit after the pause.
            out.complete(this);
            return out;
        }
        pendingPlayRequest = out;
        // Media that has not loaded yet is played all the same: play() loads what it needs,
        // and a browser may hold canplay back until something asks to play.
        return startPlaying(out);

    }
    
    private MessageEvent currPrompt;
    
    private void promptUserToPlayMedia(final ActionListener onPlay, final ActionListener onCancel) {
        if (!CN.isEdt()) {
            System.out.println("not on EDT in promptUserToPlayMedia:  Redispatching on EDT");
            CN.callSerially(new Runnable() {
                public void run() {
                    promptUserToPlayMedia(onPlay, onCancel);
                }
            });
            return;
        }
        // Let the outside webpage know that we are prompting the user for interaction
        // so that it can display the iframe containing the app if deployed headlessly.
        if (currPrompt != null && !currPrompt.getPromptPromise().isDone()) {
            currPrompt.getPromptPromise().onResult(new AsyncResult<Boolean>() {
                @Override
                public void onReady(Boolean res, Throwable err) {
                    if (err == null && res) {
                        onPlay.actionPerformed(new ActionEvent(null));
                    } else {
                        onCancel.actionPerformed(new ActionEvent(null));
                    }
                    //Window.current().dispatchEvent(createPromptResponseEvent(true));
                }
            });
            return;
        }
        
        Event evt = createJavascriptPromptEvent("MEDIA_READY");
        System.out.println("Prompting user to play media "+this);
        //System.out.println("Request is done? "+out.isDone());
        Window.current().dispatchEvent(evt);
        // Give the app developer a chance to create his own dialog
        PromptPromise result = new PromptPromise();
        final MessageEvent promptEvent = new MessageEvent(result, "Media Ready", 426);
        currPrompt = promptEvent;
        result.onResult(new AsyncResult<Boolean>() {
            @Override
            public void onReady(Boolean res, Throwable err) {
                if (err == null && res) {
                    onPlay.actionPerformed(promptEvent);
                } else {
                    onCancel.actionPerformed(promptEvent);
                }
                Window.current().dispatchEvent(createPromptResponseEvent(true));
            }
        });
        
        
        System.out.println("Dispatching prompt event.  On EDT? "+CN.isEdt());
        Display.getInstance().dispatchMessage(promptEvent);
        if (promptEvent.isConsumed()) {
            // If the app consumed this message event, that means it is handling the prompt
            // we can just return
            System.out.println("Prompt event was consumed.");
            return;
        }
        System.out.println("Prompt event was not consumed.  Showing popup prompt");
        
        currPrompt = null;
        if (playMediaSheet != null) {
            playMediaSheet.back();
            playMediaSheet = null;
        }
        final boolean[] playButtonPressed = new boolean[1];
        final Sheet sheet = new Sheet(Sheet.getCurrentSheet(), "Media Ready");
        Button playButton = new Button("Play Now");
        playButton.setMaterialIcon(FontImage.MATERIAL_PLAY_ARROW);
        playButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent arg0) {
                onPlay.actionPerformed(arg0);
                playButtonPressed[0] = true;
                sheet.back();
                Window.current().dispatchEvent(createPromptResponseEvent(true));
            }

        });
        sheet.addCloseListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent t) {

                if (!playButtonPressed[0]) {
                    onCancel.actionPerformed(t);
                    Window.current().dispatchEvent(createPromptResponseEvent(false));
                }
            }

        });
        sheet.getContentPane().setLayout(BoxLayout.y());
        sheet.getContentPane().add(FlowLayout.encloseCenter(playButton));
        playMediaSheet = sheet;
        sheet.show();
    }
    
    
    private static Event createJavascriptPromptEvent(String description) {
        return HTML5Implementation.createCustomEvent("cn1userprompt", description, 0);
    }

    // Bound in port.js: only the page can make an event its listeners receive, and theirs is
    // promised a boolean detail.
    static native Event createPromptResponseEvent(boolean response);

    private class PauseRequestInternal extends AsyncResource<Media> {

        @Override
        public void complete(Media value) {
            if (pendingPauseRequest == this) {
                pendingPauseRequest = null;
            }
            super.complete(value); //To change body of generated methods, choose Tools | Templates.
        }

        @Override
        public void error(Throwable t) {
            if (pendingPauseRequest == this) {
                pendingPauseRequest = null;
            }
            super.error(t); //To change body of generated methods, choose Tools | Templates.
        }
        
        
        
    }
    
    private PauseRequestInternal pauseAsyncInternal() {
        return pauseAsync(new PauseRequestInternal());
    }
    
    private PauseRequestInternal pauseAsync(final PauseRequestInternal out) {
        if (!CN.isEdt()) {
            CN.callSerially(new Runnable() {
                public void run() {
                    pauseAsync(out);
                }
            });
            return out;
        }
        if (out.isDone()) {
            return out;
        }
        if (el == null) {
            out.error(new IllegalStateException("Media has already been cleaned up"));
            return out;
        }
        if (pendingPlayRequest != null) {
            pendingPlayRequest.ready(new SuccessCallback<Media>() {
                @Override
                public void onSucess(Media t) {
                    if (!out.isDone()) {
                        pauseAsync(out);
                    }
                }
            }).except(new SuccessCallback<Throwable>() {
                @Override
                public void onSucess(Throwable t) {
                    if (!out.isDone()) {
                        pauseAsync(out);
                    }
                }
            });
            pendingPlayRequest = null;
            pendingPauseRequest = out;
            return out;
        }
        if (pendingPauseRequest != null && pendingPauseRequest != out) {
            pendingPauseRequest.ready(new SuccessCallback<Media>() {
                @Override
                public void onSucess(Media t) {
                    if (!out.isDone()) {
                        out.complete(t);
                    }
                }
            }).except(new SuccessCallback<Throwable>() {
                @Override
                public void onSucess(Throwable t) {
                    if (!out.isDone()) {
                        out.error(t);
                    }
                }
            });
            return out;
        }
        pendingPauseRequest = out;
        if (currentState.paused) {
            // It's already playing
            // If there is a pause pending, then we'll flush this through
            // to override the pending pause as this should hit after the pause.
            out.complete(this);
            return out;
        }
        
        final ActionListener onStateChange = new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent t) {
                if (out.isDone()) {
                    stateListeners.removeListener(this);
                    return;
                }
                StateChangeEventInternal evt = (StateChangeEventInternal)t;
                
                if (evt.newState.paused) {
                    stateListeners.removeListener(this);
                    out.complete(HTML5Media.this);
                    return;
                }
            }

        };
        stateListeners.addListener(onStateChange);
        //el.pause();
        el.pause();
        return out;
    }

    @Override
    protected void pauseImpl() {
        throw new RuntimeException("Shouldn't need this because we override pauseAsync()");
    }

    @Override
    protected void playImpl() {
        throw new RuntimeException("Shouldn't need this because we override playAsync()");
    }
    

    @Override
    public PauseRequest pauseAsync() {
        
        final PauseRequest out = new PauseRequest();
        if (!CN.isEdt()) {
            Log.e(new IllegalStateException("WARNING: Calling Media.pauseAsync off the EDT"));
            
        }
        pauseAsyncInternal().ready(new SuccessCallback<Media>() {
            @Override
            public void onSucess(Media t) {
                if (el == null) {
                    out.error(new IllegalStateException("Attempt to pause media that is already cleaned up"));
                    return;
                }
                out.complete(HTML5Media.this);
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                out.error(t);
            }
        });
        return out;
    }

    @Override
    public PlayRequest playAsync() {
        if (!CN.isEdt()) {
           Log.e(new IllegalStateException("WARNING: Calling Media.playAsync off the EDT"));
        }
        final PlayRequest out = new PlayRequest();
        if (el == null) {
            out.error(new IllegalStateException("Attempt to play media that is already cleaned up."));
            return out;
        }
        playAsyncInternal().ready(new SuccessCallback<Media>() {
            @Override
            public void onSucess(Media t) {
                if (!out.isDone()) {
                    if (el == null) {
                        out.error(new IllegalStateException("Attempt to play media that is already cleaned up"));
                        return;
                    }
                    out.complete(HTML5Media.this);
                }
            }
        }).except(new SuccessCallback<Throwable>() {
            @Override
            public void onSucess(Throwable t) {
                if (!out.isDone()) {
                    out.error(t);
                }
            }
        });
        return out;
    }
    
    

    @Override
    public int getTime() {
        if (el == null || currentState == null || !currentState.canPlay) {
            return -1;
        }
        
        return (int)(el.getCurrentTime() * 1000);
    }

    @Override
    public int getDuration() {
        if (el == null || currentState == null || !currentState.canPlay) {
            return -1;
        }
        
        return (int)(el.getDuration() * 1000);
    }

    @Override
    public boolean isPlaying() {
        if (el == null) {
            return false;
        }
        
        return currentState.playing;
    }

    @Override
    public int getVolume() {
        if (el == null) {
            return 0;
        }
        
        return (int)(el.getVolume()*100.0);
    }

    private boolean shouldSetMuteOnZeroVolume() {
        return HTML5Implementation.isIOS() && "true".equals(CN.getProperty("javascript.iosMuteOnZeroVolume", "true"));
    }
    
    @Override
    public void setVolume(int volume) {
        if (el == null) {
            return;
        }
        if (volume == 0 && shouldSetMuteOnZeroVolume()) {
            el.setMuted(true);
        } else if (shouldSetMuteOnZeroVolume()) {
            el.setMuted(false);
        }
        el.setVolume(volume/100.0);
    }

    @Override
    public void setTime(int time) {
        pendingTime = time;
        if (el == null) {
            return;
        }
        el.setCurrentTime(time/1000.0);
        waitWhileSeeking(5000);

    }

    @Override
    public void setVariable(String string, Object o) {
        if (el == null) {
            return;
        }
        if (Media.VARIABLE_NATIVE_CONTRLOLS_EMBEDDED.equals(string) && o instanceof Boolean) {
            el.setControls((Boolean)o);
        }
    }

    @Override
    public Object getVariable(String string) {
        return null;
    }

    
     @Override
    public void prepare() {
        if (el != null) {
            el.load();
        }
    }

    @Override
    public void cleanup() {
        _log("In Media.cleanup");
        
        if (el != null) {
            el.pause();
            HTMLMediaElement tmp = el;
            el = null;
            HTML5Implementation.getInstance().mediaPool().returnMediaElement(tmp);
        }
    }

    @Override
    public void setNativePlayerMode(boolean bln) {

    }

    @Override
    public boolean isNativePlayerMode() {
        return false;
    }

    @Override
    public boolean isFullScreen() {
        if (el == null) {
            return false;
        }
        if (isVideo) {
            return el.hasAttribute("playsinline");
            //return ((HTMLVideoElement)el).isDisplayingFullscreen();
        }
        return false;   
    }

    @Override
    public void setFullScreen(boolean full) {
        if (el == null) {
            return;
        }
        if (isVideo) {
            HTMLVideoElement videoEl = (HTMLVideoElement)el;

            if (full){
                videoEl.removeAttribute("playsinline");
                videoEl.enterFullscreen();
            } else {
                videoEl.setAttribute("playsinline", "");
                videoEl.exitFullscreen();
            }
        }
    }

    @Override
    public boolean isVideo() {
        return isVideo;
    }
    
    
    public class MediaComponent extends HTML5Peer {

        public MediaComponent() {
            super(HTML5Media.this.el);
        }
        
        
        @Override
        protected void initComponent() {
            super.initComponent(); 
            //el.getOwnerDocument().getBody().appendChild(el);

        }

        @Override
        protected void deinitialize() {
            super.deinitialize();
            //el.getOwnerDocument().getBody().removeChild(el);
        }
    }

    private boolean isSeeking() {
        if (HTML5Media.this.el == null) return false;
        return HTML5Media.this.el.isSeeking();
    }

    private void waitWhileSeeking(final long timeout) {
        if (!isSeeking()) return;
        final Runnable waitRunnable = new Runnable() {
            public void run() {
                long timeOutTime = System.currentTimeMillis() + timeout;
                while (timeOutTime > System.currentTimeMillis() && isSeeking()) {
                    Util.sleep(50);
                }
            }
        };
        if (CN.isEdt()) {
            CN.invokeAndBlock(waitRunnable);
        } else {
            waitRunnable.run();
        }
    }
    
    
    private static boolean isUnlocked(HTMLMediaElement el) {
        return HTML5MediaPool.isUnlocked(el);
    }
    
    private static String getMediaID(HTMLMediaElement el) {
        return HTML5MediaPool.getMediaID(el);
    }
}
