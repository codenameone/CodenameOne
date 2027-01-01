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
    private int pendingTime=-1;

    private Sheet playMediaSheet;
    /** A prompt on its way off the screen. */
    private Sheet closingSheet;
    private final EventDispatcher stateListeners = new EventDispatcher();

    /** The newest play or pause request; each one waits for the one before it. */
    private Request lastRequest;

    /** The play request the user is being asked about, if any. */
    private PlayRequestInternal prompting;

    /** Whether the page was told of a prompt and not yet that it is over. */
    private boolean promptAnnounced;
    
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
                markPlaying(true);
            }
              
        };
        final EventListener onPause = new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                markPlaying(false);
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
                new Thread(new Runnable(){
                    public void run() {
                        if (seeking) {
                            waitWhileSeeking(5000);
                        }
                        StateInternal newState = new StateInternal(currentState);
                        newState.canPlay = true;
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
                        // The element stops without a pause event when its media fails.
                        updatePlaying(false);
                        fireMediaError(createMediaException(errorMessage, code));
                    }
                }).start();
                
            }
            
        };
        final EventListener onEnd = new EventListener() {
            @Override
            public void handleEvent(Event evt) {
                if (!currentState.paused) {
                    markPlaying(false);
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
    
    /** Applies a play or pause event, off the event handler. */
    private void markPlaying(final boolean playing) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                updatePlaying(playing);
            }
        }).start();
    }

    // Copies the state here and not when the event arrived: a copy held across a wait would put
    // back what another event changed in between.
    private void updatePlaying(boolean playing) {
        if (currentState.playing == playing && currentState.paused != playing) {
            return;
        }
        StateInternal newState = new StateInternal(currentState);
        newState.playing = playing;
        newState.paused = !playing;
        setState(newState);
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
                        markPlaying(false);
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
        PlayRequestInternal out = new PlayRequestInternal();
        out.enqueue();
        return out;
    }

    
    /**
     * A play or pause request. Requests run strictly in the order they were made, each waiting
     * only for the one made before it, so no two can ever wait for each other.
     */
    private abstract class Request extends AsyncResource<Media> {
        /** Does the work. Called on the EDT when every earlier request has settled. */
        abstract void run();

        final void enqueue() {
            if (!CN.isEdt()) {
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        enqueue();
                    }
                });
                return;
            }
            if (prompting != null && this instanceof PauseRequestInternal) {
                // Nobody has to answer for media that is no longer wanted. In line before the
                // play is told, since its error callback may well play again.
                lastRequest = this;
                cancelPrompt();
                runOnEdt();
                return;
            }
            Request previous = lastRequest;
            if (previous == null || previous.isDone()) {
                lastRequest = this;
                // cn1-rule: JoinsAfterTelling - it is in line before anybody is told, on the line above
                runOnEdt();
            } else if (previous.getClass() == getClass()) {
                // The same thing is under way: share its outcome.
                previous.ready(new SuccessCallback<Media>() {
                    @Override
                    public void onSucess(Media t) {
                        complete(t);
                    }
                }).except(new SuccessCallback<Throwable>() {
                    @Override
                    public void onSucess(Throwable t) {
                        error(t);
                    }
                });
            } else {
                lastRequest = this;
                previous.ready(new SuccessCallback<Media>() {
                    @Override
                    public void onSucess(Media t) {
                        runOnEdt();
                    }
                }).except(new SuccessCallback<Throwable>() {
                    @Override
                    public void onSucess(Throwable t) {
                        runOnEdt();
                    }
                });
            }
        }

        final void runOnEdt() {
            if (!CN.isEdt()) {
                CN.callSerially(new Runnable() {
                    @Override
                    public void run() {
                        runOnEdt();
                    }
                });
                return;
            }
            if (isDone()) {
                return;
            }
            if (el == null) {
                error(new IllegalStateException("Media has already been cleaned up"));
                return;
            }
            run();
        }
    }

    private class PlayRequestInternal extends Request {
        private boolean initiatedByUserPrompt;
        private boolean disallowed;

        @Override
        void run() {
            if (disallowed && lastRequest != this) {
                // Paused while the browser or the user was still being asked.
                error(new MediaException(MediaErrorType.Aborted, "Paused before it could play"));
            } else if (currentState.playing) {
                complete(HTML5Media.this);
            } else {
                // Media that has not loaded yet is played all the same: play() loads what it
                // needs, and a browser may hold canplay back until something asks to play.
                startPlaying(this);
            }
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
    
    
    
    private void startPlaying(final PlayRequestInternal out) {
        // play() answers with a promise, so a refusal is told from a failure.
        if (!out.disallowed) {
            // This play request hasn't been disallowed yet
            // So we'll just go ahead and try to play the media.
            // If the browser blocks playback, as most modern browsers
            // do if playing media without a user interaction
            // then it will give us a not allowed error.
            // In that case we'll respond by prompting the user to play 
            // the media.
            _log("HTML5Media#startPlaying: Attempt to play media id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=false");
            attemptToPlay(out, true);
        } else {
            HTML5Implementation impl = HTML5Implementation.getInstance();
            if (out.initiatedByUserPrompt && !impl.isBacksideHookAvailable()) {
                // The user has just agreed, so do not ask again.
                attemptToPlay(out, false);
            } else if (impl.isBacksideHookAvailable()) {
                _log("HTML5Media#startPlaying:Adding back-side hook for media. id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=true");
                impl.addBacksideHook(new HTML5Implementation.JSRunnable() {
                    @Override
                    public void run() {
                        attemptToPlay(out, false);
                    }
                });
            } else {
                // We've already been disallowed once, and there are no backside hooks available
                // So we'll prompt the user to play the media, which should generate a backside
                // hook that we can use.
                _log("HTML5Media#startPlaying:Prompting user to play media because it has been disallowed once, and there are no back-side hooks available. id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=true");
                prompting = out;
                promptUserToPlayMedia(new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent t) {
                        if (prompting == out) {
                            prompting = null;
                        }
                        _log("HTML5Media#startPlaying:User confirmed playing media in prompt. id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=true");
                        if (out.isDone()) {
                            return;
                        }
                        out.initiatedByUserPrompt = true;
                        out.runOnEdt();
                    }

                }, new ActionListener() {
                    @Override
                    public void actionPerformed(ActionEvent t) {
                        if (prompting == out) {
                            prompting = null;
                        }
                        _log("HTML5Media#startPlaying:Cancelled playing media at prompt. id="+getMediaID(el)+", unlocked="+isUnlocked(el)+", disallowed=true");
                        if (out.isDone()) {
                            return;
                        }
                        
                        out.error(new MediaException(MediaErrorType.Aborted, "Play was aborted by the user"));
                    }

                });
            }
        }
    }
    
    /**
     * Makes one attempt to play and settles the request with the page's answer.
     * @param mayPrompt whether a refusal by the browser may go on to ask the user
     */
    private void attemptToPlay(final PlayRequestInternal out, final boolean mayPrompt) {
        final HTMLMediaElement playing = el;
        if (playing == null) {
            out.error(new IllegalStateException("Attempt to play media that has already been cleaned up"));
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                // The page may hold back the first play of an element until it is unlocked.
                boolean heldBack = !HTML5MediaPool.isUnlocked(playing);
                String error = playAndWait(playing);
                if (error == null && heldBack && el != playing) {
                    // Cleaned up while it was held back. It was not unlocked then, so the pool
                    // did not take it and nothing else plays it.
                    playing.pause();
                } else if (error == null && !playing.isPaused()) {
                    if (!currentState.canPlay) {
                        // The canplay event can come before its listener.
                        StateInternal ready = new StateInternal(currentState);
                        ready.canPlay = true;
                        setState(ready);
                    }
                    // The answer can overtake the element's own play event.
                    updatePlaying(true);
                }
                if (out.isDone()) {
                    return;
                }
                if (error == null) {
                    out.complete(HTML5Media.this);
                } else if (!error.startsWith("NotAllowedError")) {
                    JSOImplementations.MediaError cause = playing.getError();
                    out.error(cause == null ? new MediaException(MediaErrorType.Unknown, error)
                            : createMediaException(cause.getMessage(), cause.getCode()));
                } else if (mayPrompt && !out.initiatedByUserPrompt) {
                    out.disallowed = true;
                    out.runOnEdt();
                } else {
                    // The user already answered a prompt or has just touched the page, so
                    // asking again cannot help.
                    out.error(new MediaException(MediaErrorType.Aborted, "Media was blocked by the browser"));
                }
            }
        }).start();
    }

    
    private MessageEvent currPrompt;
    
    /** Calls off the play the user is being asked about, and takes the question away. */
    private void cancelPrompt() {
        PlayRequestInternal out = prompting;
        if (out == null) {
            return;
        }
        prompting = null;
        closePlayMediaSheet();
        if (currPrompt == null || currPrompt.getPromptPromise().isDone()) {
            // Now rather than when the sheet has left: the next prompt may be announced first,
            // and the page would take this for its answer. A prompt of the app's own stays up,
            // so that one is over when the app answers it.
            announcePromptOver(false);
        }
        out.error(new MediaException(MediaErrorType.Aborted, "Paused before it could play"));
    }

    private void announcePromptOver(boolean response) {
        if (promptAnnounced) {
            promptAnnounced = false;
            Window.current().dispatchEvent(createPromptResponseEvent(response));
        }
    }

    private void closePlayMediaSheet() {
        if (playMediaSheet != null) {
            closingSheet = playMediaSheet;
            playMediaSheet = null;
            closingSheet.back();
        }
    }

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
        promptAnnounced = true;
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
                announcePromptOver(true);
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
        if (prompting == null) {
            // The app answered the message by pausing or cleaning up.
            currPrompt = null;
            announcePromptOver(false);
            return;
        }
        System.out.println("Prompt event was not consumed.  Showing popup prompt");
        
        currPrompt = null;
        showPlayMediaSheet(prompting, onPlay, onCancel);
    }

    private void showPlayMediaSheet(final PlayRequestInternal asking, final ActionListener onPlay,
            final ActionListener onCancel) {
        if (prompting != asking) {
            // Called off while an earlier prompt was still leaving.
            return;
        }
        if (closingSheet != null && closingSheet.getComponentForm() == CN.getCurrentForm()) {
            // A sheet that leaves empties the pane this one would be shown in, and as its parent
            // it would come back when this one closes.
            // cn1-rule: TimerPastDeadline - it waits for a sheet to slide away, and whoever asked waits for a
            // person anyway
            CN.setTimeout(100, new Runnable() {
                @Override
                public void run() {
                    showPlayMediaSheet(asking, onPlay, onCancel);
                }
            });
            return;
        }
        closingSheet = null;
        final Sheet sheet = new Sheet(Sheet.getCurrentSheet(), "Media Ready");
        Button playButton = new Button("Play Now");
        playButton.setMaterialIcon(FontImage.MATERIAL_PLAY_ARROW);
        playButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent arg0) {
                onPlay.actionPerformed(arg0);
                closePlayMediaSheet();
                announcePromptOver(true);
            }

        });
        sheet.addCloseListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent t) {
                // Otherwise it was closed by its button or by a pause, which has said so.
                boolean dismissed = playMediaSheet == sheet;
                if (dismissed) {
                    playMediaSheet = null;
                }
                if (closingSheet == sheet) {
                    closingSheet = null;
                }
                if (dismissed) {
                    onCancel.actionPerformed(t);
                    announcePromptOver(false);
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

    private class PauseRequestInternal extends Request {
        @Override
        void run() {
            if (currentState.paused) {
                complete(HTML5Media.this);
                return;
            }
            if (el.isPaused()) {
                // It stopped without a pause event, so none is coming.
                updatePlaying(false);
                complete(HTML5Media.this);
                return;
            }
            stateListeners.addListener(new ActionListener() {
                @Override
                public void actionPerformed(ActionEvent t) {
                    if (((StateChangeEventInternal) t).newState.paused) {
                        stateListeners.removeListener(this);
                        complete(HTML5Media.this);
                    }
                }
            });
            el.pause();
        }
    }
    
    private PauseRequestInternal pauseAsyncInternal() {
        PauseRequestInternal out = new PauseRequestInternal();
        out.enqueue();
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
        // Only media that cannot seek yet has to be told again once it can.
        pendingTime = currentState.canPlay ? 0 : time;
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
            if (currentState.playing) {
                // Loading again stops the element without a pause event.
                updatePlaying(false);
            }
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
            cancelPrompt();
            if (currentState.playing) {
                // The pause event may find its listener gone, and a pause request waits for it.
                updatePlaying(false);
            }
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
        return el != null && HTML5MediaPool.isUnlocked(el);
    }
    
    private static String getMediaID(HTMLMediaElement el) {
        // Cleaned up while a prompt was open.
        return el == null ? "" : HTML5MediaPool.getMediaID(el);
    }
}
