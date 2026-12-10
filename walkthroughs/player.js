/*
 * The walkthrough player. It draws each scene from the page's #wt-data (written
 * by tools/walkthroughs/build.py) and plays one narration clip per scene. A
 * scene without a clip is read by the browser's own voice. No video file.
 */
(function () {
	"use strict";

	var LEAD = 0.4; // seconds before a scene's narration starts
	var TAIL = 0.5; // seconds after it ends
	var SPEEDS = [0.75, 1, 1.25, 1.5];

	var root = document.querySelector(".wt-player");
	var dataEl = document.getElementById("wt-data");

	if (!root || !dataEl) {
		return;
	}

	var data = JSON.parse(dataEl.textContent);
	var embedded = document.documentElement.classList.contains("wt-embed");

	// Embedded, tell the workbook page the player's height, so its frame fits it.
	if (embedded && "ResizeObserver" in window) {
		new ResizeObserver(function () {
			window.parent.postMessage({type: "wt-height", height: Math.ceil(document.body.getBoundingClientRect().height)}, "*");
		}).observe(document.body);
	}

	// The player's own words, in the walkthrough's language (data.lang).
	var STRINGS = {
		en: {
			agent: "Agent", agentChat: "Agent chat", captions: "Captions", chapters: "Chapters",
			full: "Full screen", inWorkbook: "In the workbook", next: "Next scene",
			note: "Some narration clips are missing, so your browser's own voice reads those scenes.",
			openStep: "Open this step in the workbook", pause: "Pause", play: "Play", playFrom: "Play from ",
			playWalkthrough: "Play the walkthrough", position: "Position", prev: "Previous scene",
			real: "Real answer", region: "Walkthrough: ",
			regionKeys: ". Space plays or pauses; arrow keys move between scenes.",
			screenshot: "Screenshot", speed: "Speed", terminal: "Terminal", watchAgain: "Watch again",
			working: "Working…", you: "You"
		},
		ja: {
			agent: "エージェント", agentChat: "エージェントのチャット", captions: "字幕", chapters: "チャプター",
			full: "全画面", inWorkbook: "ワークブックで見る", next: "次のシーン",
			note: "一部のナレーション音声がないため、そのシーンはブラウザーの音声で読み上げます。",
			openStep: "この手順をワークブックで開く", pause: "一時停止", play: "再生", playFrom: "続きから再生: ",
			playWalkthrough: "ウォークスルーを再生", position: "再生位置", prev: "前のシーン",
			real: "実際の回答", region: "ウォークスルー: ",
			regionKeys: "。スペースキーで再生と一時停止、矢印キーでシーンを移動します。",
			screenshot: "スクリーンショット", speed: "速度", terminal: "ターミナル", watchAgain: "もう一度見る",
			working: "作業中…", you: "あなた"
		}
	};
	var lang = STRINGS[data.lang] ? data.lang : "en";
	var T = Object.assign({}, STRINGS[lang], data.strings || {});
	var scenes = data.scenes;
	var starts = [];
	var total = 0;

	scenes.forEach(function (s) {
		starts.push(total);
		s.len = LEAD + s.dur + TAIL;
		total += s.len;
	});

	var state = {
		cc: true,
		cur: -1,
		last: 0,
		playing: false,
		poster: true, // a scene's settled picture is shown; Play starts that scene from its beginning
		rate: 1,
		t: 0,
		voiced: false, // the current scene's narration has been started
		voice: null // "clip" or "speech" while one is playing
	};

	try {
		if (localStorage.getItem("wt-cc") === "0") {
			state.cc = false;
		}

		var savedRate = parseFloat(localStorage.getItem("wt-rate"));

		if (SPEEDS.indexOf(savedRate) >= 0) {
			state.rate = savedRate;
		}
	}
	catch (e) {}

	var audio = new Audio();
	var preload = new Audio();

	audio.preload = "auto";
	preload.preload = "auto";

	var speech = window.speechSynthesis || null;

	// ---- DOM helpers

	function el(tag, cls, text) {
		var node = document.createElement(tag);

		if (cls) {
			node.className = cls;
		}

		if (text !== undefined && text !== null) {
			node.textContent = text;
		}

		return node;
	}

	function icon(path) {
		return '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="' + path + '"/></svg>';
	}

	var ICONS = {
		cc: "M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zm3.5 4A2.5 2.5 0 0 0 5 11.5v1A2.5 2.5 0 0 0 7.5 15H10v-1.5H7.5a1 1 0 0 1-1-1v-1a1 1 0 0 1 1-1H10V9H7.5zm7 0a2.5 2.5 0 0 0-2.5 2.5v1a2.5 2.5 0 0 0 2.5 2.5H17v-1.5h-2.5a1 1 0 0 1-1-1v-1a1 1 0 0 1 1-1H17V9h-2.5z",
		full: "M4 4h6v2H6v4H4V4zm10 0h6v6h-2V6h-4V4zM4 14h2v4h4v2H4v-6zm14 0h2v6h-6v-2h4v-4z",
		next: "M6 6l8.5 6L6 18V6zm10 0h2v12h-2V6z",
		open: "M14 3h7v7h-2V6.4l-8.3 8.3-1.4-1.4L17.6 5H14V3zM5 5h6v2H6v11h11v-5h2v7H4V5h1z",
		pause: "M6 5h4v14H6V5zm8 0h4v14h-4V5z",
		play: "M7 4.5v15L19.5 12 7 4.5z",
		prev: "M18 6v12L9.5 12 18 6zM6 6h2v12H6V6z"
	};

	// ---- Build the player

	root.innerHTML = "";

	var stage = el("div", "wt-stage");

	stage.tabIndex = 0;
	stage.setAttribute("role", "region");
	stage.setAttribute("aria-label", T.region + data.title + T.regionKeys);

	var top = el("div", "wt-top");
	var chipEl = el("span", "wt-chip");
	var titleEl = el("span", "wt-title");
	var countEl = el("span", "wt-count");

	top.append(chipEl, titleEl, countEl);

	var body = el("div", "wt-body");
	var visualEl = el("div", "wt-visual");
	var sideEl = el("aside", "wt-side");

	body.append(visualEl, sideEl);

	var capEl = el("div", "wt-cap");
	var capText = el("span");

	capEl.setAttribute("aria-live", "off");
	capEl.append(capText);

	var big = el("button", "wt-big");

	big.type = "button";
	big.innerHTML = "<b>▶</b><span></span>";
	big.querySelector("span").textContent = T.play + " · " + fmt(total);
	big.setAttribute("aria-label", T.playWalkthrough);

	stage.append(top, body, capEl, big);

	var bar = el("div", "wt-bar");

	function button(label, path, onClick) {
		var b = el("button");

		b.type = "button";
		b.title = label;
		b.setAttribute("aria-label", label);
		b.innerHTML = icon(path);
		b.addEventListener("click", onClick);

		return b;
	}

	var prevBtn = button(T.prev, ICONS.prev, function () { go(state.cur - 1); });
	var playBtn = button(T.play, ICONS.play, toggle);
	var nextBtn = button(T.next, ICONS.next, function () { go(state.cur + 1); });
	var timeEl = el("span", "wt-time");
	var seekWrap = el("div", "wt-seekwrap");
	var seek = el("input", "wt-seek");

	seek.type = "range";
	seek.min = 0;
	seek.max = total.toFixed(1);
	seek.step = 0.1;
	seek.value = 0;
	seek.setAttribute("aria-label", T.position);
	seekWrap.append(seek);

	var speedSel = el("select");

	speedSel.title = T.speed;
	speedSel.setAttribute("aria-label", T.speed);
	SPEEDS.forEach(function (r) {
		var o = el("option", null, r + "×");

		o.value = r;
		o.selected = r === state.rate;
		speedSel.append(o);
	});

	var ccBtn = button(T.captions, ICONS.cc, function () { setCC(!state.cc); });
	var wbLink = el("a", "wt-wb");

	// Embedded in a workbook page, the link scrolls that page to the step; on its own page, it opens a tab.
	wbLink.target = embedded ? "_parent" : "_blank";
	wbLink.rel = "noopener";
	wbLink.innerHTML = icon(ICONS.open) + "<span></span>";
	wbLink.querySelector("span").textContent = T.inWorkbook;
	wbLink.title = T.openStep;

	// Embedded in the page the link points to, the link has nowhere new to go.
	wbLink.hidden = embedded && !!data.hideLinkEmbedded;

	var fullBtn = button(T.full, ICONS.full, function () {
		if (document.fullscreenElement) {
			document.exitFullscreen();
		}
		else if (root.requestFullscreen) {
			root.requestFullscreen();
		}
	});

	bar.append(prevBtn, playBtn, nextBtn, timeEl, seekWrap, speedSel, ccBtn, wbLink, fullBtn);

	var note = el("div", "wt-voice-note", T.note);

	note.hidden = true;

	var chaptersEl = el("nav", "wt-chapters");

	chaptersEl.setAttribute("aria-label", T.chapters);

	var chapterBtns = (data.chapters || []).map(function (ch) {
		var idx = scenes.findIndex(function (s) { return s.id === ch[1]; });
		var b = el("button", null, ch[0]);

		b.type = "button";
		b.dataset.scene = idx;
		b.addEventListener("click", function () {
			go(idx);
			stage.focus();
		});
		chaptersEl.append(b);

		return b;
	}).filter(function (b) { return b.dataset.scene >= 0; });

	root.append(stage, bar, note, chaptersEl);

	var transcriptItems = document.querySelectorAll(".wt-transcript li");

	// ---- Scenes

	function clamp(x, a, b) {
		return Math.max(a, Math.min(b, x));
	}

	function span(p, a, b) {
		return b <= a ? (p >= b ? 1 : 0) : clamp((p - a) / (b - a), 0, 1);
	}

	function fmt(sec) {
		sec = Math.max(0, Math.round(sec));

		return Math.floor(sec / 60) + ":" + String(sec % 60).padStart(2, "0");
	}

	function windowEl(title, extra) {
		var win = el("div", "wt-win");
		var winBar = el("div", "wt-win-bar");

		winBar.innerHTML = "<i></i><i></i><i></i>";
		winBar.append(el("span", null, title));

		if (extra) {
			winBar.append(extra);
		}

		win.append(winBar);

		return {bar: winBar, win: win};
	}

	// Each builder fills the visual and returns update(p, scene time), p in 0..1.

	var builders = {
		chat: function (v) {
			var w = windowEl(T.agentChat, el("span", "wt-real", T.real));
			var chat = el("div", "wt-chat");
			var who1 = el("div", "wt-who", T.you);
			var prompt = el("div", "wt-prompt");
			var who2 = el("div", "wt-who", T.agent);
			var dots = el("div", "wt-dots", T.working);
			var answer = el("div", "wt-answer");

			who1.style.textAlign = "right";
			answer.innerHTML = v.answer;
			chat.append(who1, prompt, who2, dots, answer);
			w.win.append(chat);
			visualEl.append(w.win);

			var at = v.at || 0.3;
			var full = null;

			return function (p) {
				var tp = span(p, 0.02, at - 0.08);

				prompt.textContent = v.prompt.slice(0, Math.ceil(v.prompt.length * tp));

				var reply = p >= at - 0.04;

				who2.style.visibility = reply ? "visible" : "hidden";

				var ap = span(p, at, Math.min(0.97, at + 0.55));

				dots.style.display = reply && ap === 0 ? "block" : "none";

				if (full === null || full === 0) {
					answer.style.height = "auto";
					full = answer.scrollHeight;
				}

				answer.style.height = Math.round(full * ap) + "px";
				chat.scrollTop = chat.scrollHeight;
			};
		},

		file: function (v) {
			var tab = el("span", "wt-tab", v.name);
			var w = windowEl(v.name, null);
			var pre = el("div", "wt-file");
			var lines = v.text.split("\n");

			w.bar.querySelector("span").replaceWith(tab);

			var rows = lines.map(function () {
				var row = el("div");

				pre.append(row);

				return row;
			});

			w.win.append(pre);
			visualEl.append(w.win);

			var chars = v.text.length;

			return function (p) {
				var n = Math.ceil(chars * span(p, 0.08, 0.5));

				lines.forEach(function (line, i) {
					var show = line.slice(0, clamp(n, 0, line.length));

					rows[i].textContent = show;
					n -= line.length + 1;
				});
			};
		},

		shot: function (v) {
			var frame = el("div", "wt-frame");
			var zoom = el("div", "wt-zoom");
			var imgs = v.img.map(function (pair, i) {
				var img = el("img");

				img.src = pair[0];
				img.alt = i === 0 ? (v.tag || T.screenshot) : "";
				img.decoding = "async";
				zoom.append(img);

				return img;
			});
			var hl = null;

			if (v.hl) {
				hl = el("div", "wt-hl");
				hl.style.left = v.hl[0] * 100 + "%";
				hl.style.top = v.hl[1] * 100 + "%";
				hl.style.width = (v.hl[2] - v.hl[0]) * 100 + "%";
				hl.style.height = (v.hl[3] - v.hl[1]) * 100 + "%";
				zoom.append(hl);
			}

			frame.append(zoom);

			if (v.tag) {
				frame.append(el("div", v.tagTop ? "wt-tag wt-tag-top" : "wt-tag", v.tag));
			}

			visualEl.append(frame);

			if (v.zoom) {
				zoom.style.transformOrigin = v.zoom[0] * 100 + "% " + v.zoom[1] * 100 + "%";
			}

			return function (p) {
				var shown = 0;

				v.img.forEach(function (pair, i) {
					if (p >= pair[1]) {
						shown = i;
					}
				});
				imgs.forEach(function (img, i) {
					img.style.opacity = i <= shown ? 1 : 0;
				});

				if (hl) {
					var onImg = v.hlImg || 0;

					hl.classList.toggle("wt-in", shown === onImg && p >= (v.at || 0.3));
				}

				if (v.zoom) {
					var z = span(p, 0.15, 0.75);

					zoom.style.transform = "scale(" + (1 + 0.7 * (z * z * (3 - 2 * z))).toFixed(3) + ")";
				}
			};
		},

		term: function (v) {
			var w = windowEl(v.bar || T.terminal, null);
			var pre = el("pre", "wt-term" + (v.wide ? " wt-wide" : ""));

			w.win.append(pre);
			visualEl.append(w.win);

			// Lay the lines out on a timeline: each command is typed, then its output appears.
			var steps = [];
			var weight = 0;

			v.lines.forEach(function (line) {
				var cmds = line.cmd ? line.cmd.split("\n") : [];
				var outs = line.out ? line.out.split("\n") : [];
				var tw = Math.max(10, line.cmd.length) * 0.6;
				var ow = outs.length ? 14 + outs.length * 2 : 0;

				steps.push({cmds: cmds, hit: line.hit, outs: outs, ow: ow, tw: tw});
				weight += tw + ow;
			});

			var a = 0.05;
			var b = 0.72;
			var pos = a;

			steps.forEach(function (st) {
				st.t0 = pos;
				pos += (b - a) * st.tw / weight;
				st.t1 = pos;
				pos += (b - a) * st.ow / weight;
				st.t2 = pos;
			});

			return function (p) {
				var frag = document.createDocumentFragment();
				var cursorPlaced = false;

				steps.forEach(function (st, i) {
					if (p < st.t0 && i > 0) {
						return;
					}

					var typed = st.cmds.join("\n").length;
					var n = Math.ceil(typed * span(p, st.t0, st.t1));

					st.cmds.forEach(function (cmd, j) {
						if (j > 0 && n <= 0) {
							return;
						}

						var comment = /^\s*#/.test(cmd);

						frag.append(el("span", "wt-ps", v.prompt || "$ "));
						frag.append(el("span", comment ? "wt-comment" : null, cmd.slice(0, clamp(n, 0, cmd.length))));

						if (n <= cmd.length && !cursorPlaced) {
							frag.append(el("span", "wt-cursor"));
							cursorPlaced = true;
						}

						frag.append("\n");
						n -= cmd.length + 1;
					});

					var shown = Math.ceil(st.outs.length * span(p, st.t1 + 0.02, st.t2));

					st.outs.slice(0, shown).forEach(function (line) {
						var lit = st.hit && line.indexOf(st.hit) >= 0 && p >= st.t2;

						frag.append(el("span", lit ? "wt-out wt-hit" : "wt-out", line), "\n");
					});
				});

				if (!cursorPlaced && p >= steps[steps.length - 1].t2) {
					frag.append(el("span", "wt-ps", v.prompt || "$ "), el("span", "wt-cursor"));
				}

				pre.replaceChildren(frag);
			};
		},

		title: function (v) {
			var list = el("ol", "wt-items");
			var items = v.items.map(function (text) {
				var li = el("li", null, text);

				list.append(li);

				return li;
			});

			visualEl.append(list);

			return function (p) {
				items.forEach(function (li, i) {
					li.classList.toggle("wt-in", p >= 0.06 + i * 0.06);
				});
			};
		}
	};

	var update = function () {};
	var cards = [];
	var sentences = [];

	function enter(i) {
		stopVoice();
		state.cur = i;
		state.voiced = false;

		var s = scenes[i];

		chipEl.textContent = s.chip;
		titleEl.textContent = s.title;
		countEl.textContent = i + 1 + " / " + scenes.length;
		wbLink.href = s.href;
		visualEl.replaceChildren();
		sideEl.replaceChildren();
		cards = s.side.map(function (c) {
			var card = el("div", "wt-card" + (c.warn ? " wt-warn" : ""));
			var text = el("div", "wt-card-text");

			text.innerHTML = c.html;
			card.append(el("div", "wt-card-label", c.label), text);
			sideEl.append(card);

			return card;
		});
		update = (builders[s.visual.type] || builders.title)(s.visual);

		// Captions: one sentence at a time, timed by its share of the text.
		// A Japanese sentence ends with 。, ？ or ！, with no space after it.
		var parts = s.cap.match(/.+?(?:[.?!](?=\s|$)|[。？！]|$)/g) || [s.cap];
		var count = 0;
		var length = s.cap.length || 1;

		sentences = parts.map(function (text) {
			count += text.length;

			return {end: count / length, text: text.trim()};
		}).filter(function (x) { return x.text; });

		chapterBtns.forEach(function (b, k) {
			var from = +b.dataset.scene;
			var to = k + 1 < chapterBtns.length ? +chapterBtns[k + 1].dataset.scene : scenes.length;
			var now = i >= from && i < to;

			b.classList.toggle("wt-now", now);

			if (now) {
				b.setAttribute("aria-current", "step");
			}
			else {
				b.removeAttribute("aria-current");
			}
		});
		transcriptItems.forEach(function (li, k) {
			li.classList.toggle("wt-now", k === i);
		});

		var next = scenes[i + 1];

		if (next && next.audio) {
			preload.src = next.audio;
		}

		next && next.visual.img && next.visual.img.forEach(function (pair) {
			new Image().src = pair[0];
		});
	}

	function draw() {
		var s = scenes[state.cur];
		var local = state.t - starts[state.cur];
		var p = clamp(local / s.len, 0, 1);

		update(p, local);
		cards.forEach(function (card, k) {
			card.classList.toggle("wt-in", p >= 0.1 + k * 0.09);
		});

		var f = clamp((local - LEAD) / s.dur, 0, 1);
		var line = sentences.find(function (x) { return f <= x.end + 0.0001; }) || sentences[sentences.length - 1];
		var text = line ? line.text : "";

		if (capText.textContent !== text) {
			capText.textContent = text;
		}

		timeEl.textContent = fmt(state.t) + " / " + fmt(total);

		if (document.activeElement !== seek) {
			seek.value = state.t.toFixed(1);
		}
	}

	// ---- Narration

	function stopVoice() {
		audio.pause();
		audio.onended = null;

		if (speech && state.voice === "speech") {
			speech.cancel();
		}

		state.voice = null;
	}

	function speak(s) {
		if (!speech || typeof SpeechSynthesisUtterance === "undefined") {
			return;
		}

		if (state.voice === "speech" && state.spokenFor === state.cur) {
			return;
		}

		note.hidden = false;
		speech.cancel();
		state.spokenFor = state.cur;

		var u = new SpeechSynthesisUtterance(s.say);
		var prefix = new RegExp("^" + lang + "(-|_|$)", "i");
		var voices = speech.getVoices().filter(function (x) { return prefix.test(x.lang); });

		u.lang = lang === "ja" ? "ja-JP" : "en-US";

		if (voices.length) {
			u.voice = voices.find(function (x) { return /natural|neural|google|samantha|aria|jenny|kyoko|nanami/i.test(x.name); }) || voices[0];
		}

		u.rate = state.rate;
		state.voice = "speech";
		speech.speak(u);
	}

	function startVoice(offset) {
		var s = scenes[state.cur];

		state.voiced = true;

		if (s.audio && !s.audioFailed) {
			var resolved = new URL(s.audio, document.baseURI).href;

			if (audio.src !== resolved) {
				audio.src = s.audio;
			}

			audio.playbackRate = state.rate;
			state.voice = "clip";

			var seekTo = function () {
				try {
					audio.currentTime = offset;
				}
				catch (e) {}
			};

			if (audio.readyState >= 1) {
				seekTo();
			}
			else {
				audio.addEventListener("loadedmetadata", seekTo, {once: true});
			}

			var playing = audio.play();

			if (playing && playing.catch) {
				playing.catch(function (err) {
					// An aborted load (a seek) is not a failure; the error event may have handled it already.
					if ((err && err.name === "AbortError") || state.voice !== "clip") {
						return;
					}

					s.audioFailed = true;
					state.voice = null;

					if (state.playing && offset < 0.6) {
						speak(s);
					}
				});
			}
		}
		else if (offset < 0.6) {
			speak(s);
		}
	}

	audio.addEventListener("error", function () {
		var s = scenes[state.cur];

		if (state.voice === "clip" && s && s.audio) {
			s.audioFailed = true;
			state.voice = null;

			if (state.playing && state.t - starts[state.cur] - LEAD < 0.8) {
				speak(s);
			}
		}
	});

	// ---- Clock

	function sceneAt(t) {
		var i = 0;

		while (i + 1 < scenes.length && starts[i + 1] <= t) {
			i++;
		}

		return i;
	}

	function tick(now) {
		var dt = state.last ? Math.min(0.25, (now - state.last) / 1000) : 0;

		state.last = now;

		if (state.playing) {
			var s = scenes[state.cur];
			var local = state.t - starts[state.cur];

			if (state.voice === "clip" && !audio.paused && !audio.ended) {
				// The clip is the clock while it plays, so the picture never runs ahead of the voice.
				state.t = Math.max(state.t, starts[state.cur] + LEAD + audio.currentTime);
			}
			else if (state.voice === "clip" && audio.paused && !audio.ended && local >= LEAD) {
				// Still loading: wait for it, up to a point.
				s.wait = (s.wait || 0) + dt;

				if (s.wait > 4) {
					s.audioFailed = true;
					stopVoice();
				}
			}
			else {
				state.t += dt * state.rate;
			}

			local = state.t - starts[state.cur];

			if (!state.voiced && local >= LEAD && local < LEAD + s.dur) {
				startVoice(local - LEAD);
			}

			if (state.t >= total) {
				state.t = total;
				pause();
				big.hidden = false;
				big.querySelector("b").textContent = "↻";
				big.querySelector("span").textContent = T.watchAgain;
			}
			else {
				var idx = sceneAt(state.t);

				if (idx !== state.cur) {
					enter(idx);
				}
			}
		}

		draw();
		requestAnimationFrame(tick);
	}

	// ---- Controls

	function play() {
		if (state.t >= total - 0.05) {
			seekTo(0);
		}
		else if (state.poster) {
			seekTo(starts[state.cur]);
		}

		state.poster = false;

		state.playing = true;
		big.hidden = true;
		playBtn.innerHTML = icon(ICONS.pause);
		playBtn.title = T.pause;
		playBtn.setAttribute("aria-label", T.pause);

		var local = state.t - starts[state.cur];

		state.voiced = false;

		if (local >= LEAD && local < LEAD + scenes[state.cur].dur) {
			startVoice(local - LEAD);
		}
	}

	function pause() {
		state.playing = false;
		stopVoice();
		playBtn.innerHTML = icon(ICONS.play);
		playBtn.title = T.play;
		playBtn.setAttribute("aria-label", T.play);
	}

	function toggle() {
		if (state.playing) {
			pause();
		}
		else {
			play();
		}
	}

	function seekTo(t) {
		var wasPlaying = state.playing;

		stopVoice();
		state.t = clamp(t, 0, total);

		var idx = sceneAt(state.t);

		if (idx !== state.cur) {
			enter(idx);
		}

		state.voiced = false;

		if (wasPlaying) {
			var local = state.t - starts[state.cur];

			if (local >= LEAD && local < LEAD + scenes[state.cur].dur) {
				startVoice(local - LEAD);
			}
		}

		draw();
	}

	function go(i) {
		if (i < 0 || i >= scenes.length) {
			return;
		}

		big.hidden = true;

		// Land on the scene's settled picture when paused, at its start when playing.
		seekTo(starts[i] + (state.playing ? 0 : scenes[i].len * 0.85));
		state.poster = !state.playing;
		location.replace("#" + scenes[i].id);
	}

	function setCC(on) {
		state.cc = on;
		root.classList.toggle("wt-nocc", !on);
		ccBtn.classList.toggle("wt-on", on);
		ccBtn.setAttribute("aria-pressed", on ? "true" : "false");

		try {
			localStorage.setItem("wt-cc", on ? "1" : "0");
		}
		catch (e) {}
	}

	big.addEventListener("click", function () {
		play();
		stage.focus();
	});
	seek.addEventListener("input", function () {
		state.poster = false;
		seekTo(parseFloat(seek.value));
	});
	speedSel.addEventListener("change", function () {
		state.rate = parseFloat(speedSel.value);
		audio.playbackRate = state.rate;

		try {
			localStorage.setItem("wt-rate", String(state.rate));
		}
		catch (e) {}
	});
	stage.addEventListener("click", function (e) {
		if (e.target === big || big.contains(e.target) || e.target.closest("a")) {
			return;
		}

		toggle();
	});
	root.addEventListener("keydown", function (e) {
		if (e.target.closest("select, input") && e.key !== " ") {
			return;
		}

		if (e.key === " " || e.key === "k") {
			if (e.target.closest("button, a, select")) {
				return;
			}

			e.preventDefault();
			toggle();
		}
		else if (e.key === "ArrowRight") {
			e.preventDefault();
			go(state.cur + 1);
		}
		else if (e.key === "ArrowLeft") {
			e.preventDefault();
			go(state.t - starts[state.cur] > 2 && state.playing ? state.cur : state.cur - 1);
		}
		else if (e.key === "c") {
			setCC(!state.cc);
		}
		else if (e.key === "f") {
			fullBtn.click();
		}
	});
	document.addEventListener("visibilitychange", function () {
		if (document.hidden && state.playing && state.voice === "speech") {
			pause();
		}
	});

	// Transcript links still go to the workbook; a click on the line itself plays from there.
	transcriptItems.forEach(function (li, k) {
		li.addEventListener("click", function (e) {
			if (e.target.closest("a")) {
				return;
			}

			go(k);
			root.scrollIntoView({behavior: "smooth", block: "start"});
		});
	});

	setCC(state.cc);

	var startAt = scenes.findIndex(function (s) { return "#" + s.id === location.hash; });

	enter(Math.max(0, startAt));
	state.t = startAt > 0 ? starts[startAt] + scenes[startAt].len * 0.85 : scenes[0].len * 0.5;

	if (startAt > 0) {
		big.querySelector("span").textContent = T.playFrom + scenes[startAt].chip + " · " + scenes[startAt].title;
	}

	if (speech) {
		speech.getVoices();
	}

	requestAnimationFrame(tick);
})();
