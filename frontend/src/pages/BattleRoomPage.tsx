import {
  ArrowRight,
  Award,
  Check,
  CheckCircle2,
  Clock,
  Copy,
  Crown,
  Hourglass,
  LogOut,
  Medal,
  Play,
  Trophy,
  Wifi,
  WifiOff,
  XCircle,
} from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { MatchCountdownOverlay, useLaunchCountdown } from '../components/MatchCountdownOverlay';
import { ToastBanner, type ToastItem } from '../components/ToastBanner';
import { ui } from '../components/ui';
import { useAuth } from '../context/AuthContext';
import { ApiError, battleApi } from '../services/api';
import { getSeenQuestionIds, recordSeenQuestionIds } from '../services/seenQuestions';
import { useBattleSocket } from '../services/useBattleSocket';
import { useQuizHotkeys, useSerializedStepQueue } from '../services/useQuizControls';
import type {
  BattleLeaderboardEntry,
  BattleQuestionView,
  BattleRoomEvent,
  BattleRoomStateResponse,
  OptionChoice,
} from '../types/api';

const OPTIONS: OptionChoice[] = ['A', 'B', 'C', 'D'];

interface UserTheme {
  dot: string;
  chip: string;
  borderLeft: string;
}

const USER_THEMES: UserTheme[] = [
  {
    dot: 'bg-[#7c3aed] dark:bg-[#a855f7]',
    chip: 'border-[#ddd6fe] bg-[#f5f3ff] text-[#6d28d9] dark:border-purple-400/30 dark:bg-purple-500/15 dark:text-purple-300',
    borderLeft: 'border-l-[#7c3aed] dark:border-l-[#a855f7]',
  },
  {
    dot: 'bg-[#0284c7] dark:bg-sky-400',
    chip: 'border-[#bae6fd] bg-[#f0f9ff] text-[#0369a1] dark:border-sky-400/30 dark:bg-sky-500/15 dark:text-sky-300',
    borderLeft: 'border-l-[#0284c7] dark:border-l-sky-400',
  },
  {
    dot: 'bg-[#059669] dark:bg-emerald-400',
    chip: 'border-[#a7f3d0] bg-[#ecfdf5] text-[#047857] dark:border-emerald-400/30 dark:bg-emerald-500/15 dark:text-emerald-300',
    borderLeft: 'border-l-[#059669] dark:border-l-emerald-400',
  },
  {
    dot: 'bg-[#d97706] dark:bg-amber-400',
    chip: 'border-[#fde68a] bg-[#fffbeb] text-[#b45309] dark:border-amber-400/30 dark:bg-amber-500/15 dark:text-amber-300',
    borderLeft: 'border-l-[#d97706] dark:border-l-amber-400',
  },
  {
    dot: 'bg-[#db2777] dark:bg-pink-400',
    chip: 'border-[#fbcfe8] bg-[#fdf2f8] text-[#be185d] dark:border-pink-400/30 dark:bg-pink-500/15 dark:text-pink-300',
    borderLeft: 'border-l-[#db2777] dark:border-l-pink-400',
  },
  {
    dot: 'bg-[#0d9488] dark:bg-teal-400',
    chip: 'border-[#99f6e4] bg-[#f0fdfa] text-[#0f766e] dark:border-teal-400/30 dark:bg-teal-500/15 dark:text-teal-300',
    borderLeft: 'border-l-[#0d9488] dark:border-l-teal-400',
  },
];

function getUserTheme(username: string): UserTheme {
  let hash = 0;
  for (let i = 0; i < username.length; i++) {
    hash = (hash * 31 + username.charCodeAt(i)) >>> 0;
  }
  return USER_THEMES[hash % USER_THEMES.length];
}

function formatOrdinal(rank: number): string {
  const mod100 = rank % 100;
  if (mod100 >= 11 && mod100 <= 13) return `${rank}th`;
  switch (rank % 10) {
    case 1:
      return `${rank}st`;
    case 2:
      return `${rank}nd`;
    case 3:
      return `${rank}rd`;
    default:
      return `${rank}th`;
  }
}

function formatClock(totalSeconds: number): string {
  const mins = Math.floor(totalSeconds / 60);
  const secs = totalSeconds % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

function formatDurationLabel(seconds: number): string {
  if (seconds < 60) return `${seconds}s`;
  const mins = Math.round(seconds / 60);
  return mins === 1 ? '1 min' : `${mins} min`;
}

function renderRankIcon(rank: number, size = 16) {
  if (rank === 1) {
    return <Crown size={size} className="shrink-0 text-[#b45309] dark:text-amber-400" />;
  }
  if (rank === 2) {
    return <Medal size={size} className="shrink-0 text-[#6d28d9] dark:text-[#c084fc]" />;
  }
  if (rank === 3) {
    return <Award size={size} className="shrink-0 text-[#c2410c] dark:text-orange-400" />;
  }
  return null;
}

function getScoreBadgeClasses(entry: BattleLeaderboardEntry, questionCount: number): string {
  const ratio = questionCount > 0 ? entry.correctAnswers / questionCount : 0;
  if (ratio >= 0.75) {
    return 'border-[#a7f3d0] bg-[#ecfdf5] text-[#047857] dark:border-emerald-400/35 dark:bg-emerald-500/15 dark:text-emerald-300';
  }
  if (ratio >= 0.4) {
    return 'border-[#ddd6fe] bg-[#f5f3ff] text-[#6d28d9] dark:border-purple-400/35 dark:bg-purple-500/15 dark:text-purple-300';
  }
  if (entry.score > 0) {
    return 'border-[#fde68a] bg-[#fffbeb] text-[#b45309] dark:border-amber-400/35 dark:bg-amber-500/15 dark:text-amber-300';
  }
  return 'border-[#fecaca] bg-[#fef2f2] text-[#b91c1c] dark:border-red-400/35 dark:bg-red-500/15 dark:text-red-300';
}

function getPodiumCardClasses(rank: number): string {
  if (rank === 1) {
    return 'border-[#fcd34d] bg-[#fffbeb]/80 dark:border-amber-400/40 dark:bg-amber-500/10';
  }
  if (rank === 2) {
    return 'border-[#ddd6fe] bg-[#f5f3ff]/80 dark:border-purple-400/40 dark:bg-purple-500/10';
  }
  return 'border-[#fed7aa] bg-[#fff7ed]/80 dark:border-orange-400/35 dark:bg-orange-500/10';
}

export function BattleRoomPage() {
  const { roomCode } = useParams<{ roomCode: string }>();
  const normalizedCode = roomCode?.toUpperCase() ?? '';
  const { user, token } = useAuth();
  const navigate = useNavigate();

  const [room, setRoom] = useState<BattleRoomStateResponse | null>(null);
  const [questions, setQuestions] = useState<BattleQuestionView[]>([]);
  const [displayIndex, setDisplayIndex] = useState<number>(0);
  const [leaderboard, setLeaderboard] = useState<BattleLeaderboardEntry[]>([]);
  const [selectedOption, setSelectedOption] = useState<OptionChoice | null>(null);
  const [remainingSec, setRemainingSec] = useState<number>(0);
  const [eventsLog, setEventsLog] = useState<Array<{ id: number; text: string; type: string }>>([]);
  const [toasts, setToasts] = useState<ToastItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [launchPending, setLaunchPending] = useState(false);
  const [submittingFinal, setSubmittingFinal] = useState(false);

  const launchActiveRef = useRef(false);
  const { countdown, startCountdown, cancelCountdown } = useLaunchCountdown();

  const beginLaunchSequence = useCallback(() => {
    if (launchActiveRef.current) return;
    launchActiveRef.current = true;
    setLaunchPending(true);
    startCountdown().finally(() => {
      launchActiveRef.current = false;
      setLaunchPending(false);
    });
  }, [startCountdown]);

  const stopLaunchSequence = useCallback(() => {
    launchActiveRef.current = false;
    cancelCountdown();
    setLaunchPending(false);
  }, [cancelCountdown]);

  const displayIndexRef = useRef(0);
  displayIndexRef.current = displayIndex;
  const questionsLengthRef = useRef(0);
  questionsLengthRef.current = questions.length;
  const { resetQueue, hasPending, getGeneration, awaitQueue, enqueueStep } = useSerializedStepQueue();

  const pushToast = useCallback((kind: ToastItem['kind'], text: string) => {
    const id = Date.now() + Math.random();
    setToasts((prev) => [...prev.slice(-3), { id, kind, text }]);
    window.setTimeout(() => {
      setToasts((prev) => prev.filter((t) => t.id !== id));
    }, 4000);
  }, []);

  const syncFromState = useCallback(
    (state: BattleRoomStateResponse, options?: { forceReset?: boolean }) => {
      const forceReset = Boolean(options?.forceReset);
      setRoom((prev) => {
        if (state.status !== 'IN_PROGRESS' || state.viewerFinished) {
          return state;
        }
        if (hasPending() && !forceReset && prev) {
          return {
            ...state,
            questions: prev.questions.length > 0 ? prev.questions : state.questions,
            currentQuestion: prev.currentQuestion ?? state.currentQuestion,
          };
        }
        return state;
      });
      setLeaderboard(state.participants);

      if (state.status !== 'IN_PROGRESS' || state.viewerFinished) {
        resetQueue();
        setSubmittingFinal(false);
        setQuestions([]);
        setDisplayIndex(0);
        setSelectedOption(null);
        return;
      }

      const nextPool =
        state.questions && state.questions.length > 0
          ? state.questions
          : state.currentQuestion
            ? [state.currentQuestion]
            : [];
      if (nextPool.length > 0) {
        setQuestions(nextPool);
        if (state.questions && state.questions.length > 0) {
          recordSeenQuestionIds(
            user?.id,
            state.category,
            state.difficulty,
            state.questions.map((q) => q.questionId),
            `b:${state.roomCode}:${state.startedAt ?? ''}`
          );
        }
      }

      if (forceReset) {
        resetQueue();
        setSubmittingFinal(false);
      } else if (hasPending()) {
        return;
      }

      const serverIndex = state.currentQuestion ? Math.max(0, state.currentQuestion.questionNumber - 1) : 0;
      const activeQ = nextPool[serverIndex] ?? state.currentQuestion;
      if (forceReset || questionsLengthRef.current === 0 || serverIndex !== displayIndexRef.current) {
        setDisplayIndex(serverIndex);
        setSelectedOption(activeQ?.selectedOption ?? null);
      } else if (activeQ?.selectedOption) {
        setSelectedOption(activeQ.selectedOption);
      }
    },
    [hasPending, resetQueue, user?.id]
  );

  const loadRoom = useCallback(async () => {
    if (!normalizedCode) return;
    resetQueue();
    setSubmittingFinal(false);
    setLoading(true);
    setError(null);
    try {
      const state = await battleApi.getRoom(normalizedCode);
      syncFromState(state, { forceReset: true });
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Unable to load battle room');
    } finally {
      setLoading(false);
    }
  }, [normalizedCode, resetQueue, syncFromState]);

  useEffect(() => {
    loadRoom();
  }, [loadRoom]);

  const isParticipant = Boolean(room?.participants.some((p) => p.username === user?.username));
  const socketEnabled = Boolean(
    room && isParticipant && (room.status === 'WAITING' || room.status === 'IN_PROGRESS')
  );

  const handleRoomEvent = useCallback(
    (ev: BattleRoomEvent) => {
      setEventsLog((prev) => [{ id: Date.now() + Math.random(), text: ev.message, type: ev.type }, ...prev.slice(0, 19)]);

      if (ev.room?.participants) {
        setLeaderboard(ev.room.participants);
      }

      if (ev.room) {
        setRoom((prev) => {
          const next = ev.room!;
          if (!prev) return next;
          // Broadcast updates come with viewerUserId=null, so preserve this player's active question/pool/review state
          return {
            ...next,
            currentQuestion: next.status === 'IN_PROGRESS' ? prev.currentQuestion : null,
            questions: next.status === 'IN_PROGRESS' ? prev.questions : [],
            viewerFinished: next.status === 'IN_PROGRESS' ? prev.viewerFinished : next.viewerFinished,
            review: next.status === 'COMPLETED' ? prev.review : [],
          };
        });
      }

      if (ev.type === 'MATCH_STARTED') {
        beginLaunchSequence();
        battleApi.joinRoom(normalizedCode).then((s) => syncFromState(s, { forceReset: true })).catch(() => {});
      } else if (ev.type === 'MATCH_COMPLETED') {
        stopLaunchSequence();
        resetQueue();
        setSubmittingFinal(false);
        pushToast('success', ev.message);
        battleApi.getRoom(normalizedCode).then((s) => syncFromState(s, { forceReset: true })).catch(() => {});
      } else if (ev.type === 'PLAYER_DISCONNECTED') {
        pushToast('warn', ev.message);
      } else if (ev.type === 'PLAYER_RECONNECTED') {
        pushToast('success', ev.message);
      } else if (ev.type === 'ROOM_CANCELLED') {
        stopLaunchSequence();
        resetQueue();
        setSubmittingFinal(false);
        pushToast('error', ev.message);
      }
    },
    [beginLaunchSequence, normalizedCode, pushToast, resetQueue, stopLaunchSequence, syncFromState]
  );

  const handleWsError = useCallback(
    (msg: string) => {
      pushToast('error', msg);
    },
    [pushToast]
  );

  const { wsStatus, sendReady, sendStart } = useBattleSocket({
    roomCode: normalizedCode,
    token,
    enabled: socketEnabled,
    onEvent: handleRoomEvent,
    onWsError: handleWsError,
  });

  useEffect(() => {
    if (wsStatus === 'connected' && isParticipant) {
      awaitQueue()
        .then(() => battleApi.joinRoom(normalizedCode))
        .then((s) => syncFromState(s))
        .catch(() => {});
    }
  }, [wsStatus, isParticipant, normalizedCode, awaitQueue, syncFromState]);

  useEffect(() => {
    if (!room || room.status !== 'IN_PROGRESS' || !room.matchDeadline) return;
    let fallbackTriggered = false;
    const deadlineMs = new Date(room.matchDeadline).getTime();
    const tick = () => {
      const diff = deadlineMs - Date.now();
      const rawSec = Math.max(0, Math.ceil(diff / 1000));
      const nextSec = Math.min(room.durationSeconds, rawSec);
      setRemainingSec(nextSec);
      if (diff <= -800 && !fallbackTriggered) {
        fallbackTriggered = true;
        awaitQueue()
          .then(() => battleApi.getRoom(normalizedCode))
          .then((s) => syncFromState(s, { forceReset: true }))
          .catch(() => {});
      }
    };
    tick();
    const timer = window.setInterval(tick, 250);
    return () => window.clearInterval(timer);
  }, [room?.roomCode, room?.status, room?.matchDeadline, normalizedCode, awaitQueue, syncFromState]);

  const me = leaderboard.find((p) => p.username === user?.username);
  const isHost = room?.hostUsername === user?.username;
  const allReady = leaderboard.length >= 2 && leaderboard.every((p) => p.host || p.ready);

  const handleJoin = async () => {
    setBusy(true);
    setError(null);
    try {
      const joined = await battleApi.joinRoom(normalizedCode);
      syncFromState(joined);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Unable to join room');
    } finally {
      setBusy(false);
    }
  };

  const handleToggleReady = async () => {
    if (!me) return;
    const nextReady = !me.ready;
    if (!sendReady(nextReady)) {
      try {
        const res = await battleApi.toggleReady(normalizedCode, nextReady);
        syncFromState(res);
      } catch (err) {
        pushToast('error', err instanceof ApiError ? err.message : 'Failed to toggle ready');
      }
    }
  };

  const handleStartMatch = async () => {
    setBusy(true);
    const excludeQuestionIds = getSeenQuestionIds(user?.id, room?.category, room?.difficulty);
    beginLaunchSequence();
    try {
      if (!sendStart(excludeQuestionIds)) {
        const res = await battleApi.startMatch(
          normalizedCode,
          excludeQuestionIds.length > 0 ? excludeQuestionIds : undefined
        );
        syncFromState(res);
      }
    } catch (err) {
      stopLaunchSequence();
      pushToast('error', err instanceof ApiError ? err.message : 'Could not start match');
    } finally {
      setBusy(false);
    }
  };

  const handleLeave = async () => {
    setBusy(true);
    try {
      await battleApi.leaveRoom(normalizedCode);
    } catch {
      // Room may already be cleaned up after completion/cancel; still return cleanly
    } finally {
      setBusy(false);
      navigate('/');
    }
  };

  const handleCancel = async () => {
    setBusy(true);
    try {
      const cancelled = await battleApi.cancelRoom(normalizedCode);
      syncFromState(cancelled);
    } catch (err) {
      pushToast('error', err instanceof ApiError ? err.message : 'Unable to cancel room');
    } finally {
      setBusy(false);
    }
  };

  const activePool = useMemo(() => {
    if (questions.length > 0) return questions;
    return room?.currentQuestion ? [room.currentQuestion] : [];
  }, [questions, room?.currentQuestion]);

  const displayedQuestion = activePool[displayIndex] ?? room?.currentQuestion ?? null;

  const handleOptionSelect = useCallback(
    (opt: OptionChoice) => {
      if (
        !isParticipant ||
        !room ||
        room.status !== 'IN_PROGRESS' ||
        room.viewerFinished ||
        submittingFinal ||
        remainingSec <= 0 ||
        !displayedQuestion ||
        displayedQuestion.alreadyAnswered
      ) {
        return;
      }
      setSelectedOption(opt);
    },
    [isParticipant, room, submittingFinal, remainingSec, displayedQuestion]
  );

  const handleNextClick = useCallback(async () => {
    if (!room || room.status !== 'IN_PROGRESS' || !displayedQuestion || submittingFinal || remainingSec <= 0) return;
    if (!displayedQuestion.alreadyAnswered && !selectedOption) return;

    const choiceToSend = displayedQuestion.alreadyAnswered ? undefined : (selectedOption ?? undefined);
    const totalCount = room.questionCount || activePool.length;
    const canAdvanceImmediately = displayIndex + 1 < totalCount && displayIndex + 1 < activePool.length;

    if (canAdvanceImmediately) {
      const nextIdx = displayIndex + 1;
      const nextPrompt = activePool[nextIdx];
      setDisplayIndex(nextIdx);
      setSelectedOption(nextPrompt?.selectedOption ?? null);

      enqueueStep(() => battleApi.nextQuestion(normalizedCode, choiceToSend), {
        onSuccess: (nextState) => {
          if (nextState.status === 'COMPLETED' || nextState.status === 'CANCELLED' || nextState.viewerFinished) {
            syncFromState(nextState, { forceReset: true });
            return true;
          }
          setRoom((prev) =>
            prev
              ? {
                  ...nextState,
                  questions: prev.questions.length > 0 ? prev.questions : nextState.questions,
                  currentQuestion: prev.currentQuestion,
                }
              : nextState
          );
          setLeaderboard(nextState.participants);
          return false;
        },
        onFailure: async (err) => {
          pushToast('error', err instanceof ApiError ? err.message : 'Unable to save answer — syncing match state');
          try {
            const recovered = await battleApi.getRoom(normalizedCode);
            syncFromState(recovered, { forceReset: true });
          } catch {
            // ignore recovery error
          }
        },
      });
      return;
    }

    const generation = getGeneration();
    setSubmittingFinal(true);
    try {
      await awaitQueue();
      if (getGeneration() !== generation) return;
      const nextState = await battleApi.nextQuestion(normalizedCode, choiceToSend);
      syncFromState(nextState, { forceReset: true });
    } catch (err) {
      if (getGeneration() !== generation) return;
      pushToast('error', err instanceof ApiError ? err.message : 'Unable to advance question');
      try {
        const recovered = await battleApi.getRoom(normalizedCode);
        syncFromState(recovered, { forceReset: true });
      } catch {
        // ignore
      }
    } finally {
      setSubmittingFinal(false);
    }
  }, [
    room,
    displayedQuestion,
    submittingFinal,
    remainingSec,
    selectedOption,
    activePool,
    displayIndex,
    enqueueStep,
    normalizedCode,
    syncFromState,
    pushToast,
    getGeneration,
    awaitQueue,
  ]);

  useQuizHotkeys({
    enabled: Boolean(
      !launchPending &&
        isParticipant &&
        room?.status === 'IN_PROGRESS' &&
        !room.viewerFinished &&
        displayedQuestion &&
        remainingSec > 0 &&
        !submittingFinal
    ),
    canNext: Boolean(
      !launchPending && (selectedOption || displayedQuestion?.alreadyAnswered) && remainingSec > 0 && !submittingFinal
    ),
    onSelect: handleOptionSelect,
    onNext: handleNextClick,
  });

  const copyCode = () => {
    navigator.clipboard?.writeText(normalizedCode);
    pushToast('info', `Copied room code ${normalizedCode}`);
  };

  if (loading) {
    return (
      <main className={ui.page}>
        <div className={ui.card}>Connecting to battle room {normalizedCode}...</div>
      </main>
    );
  }

  if (error || !room) {
    return (
      <main className={ui.pageNarrow}>
        <div className={`${ui.alertBase} ${ui.badgeDanger} mb-4`}>
          <span>{error || 'Room not found'}</span>
        </div>
        <Link to="/" className={`${ui.btnBase} ${ui.btnSecondary}`}>
          Return to Arena Hub
        </Link>
      </main>
    );
  }

  if (launchPending && room) {
    return (
      <MatchCountdownOverlay
        count={countdown ?? 1}
        title="Starting Live Battle"
        subtitle="Selecting non-repeating questions and syncing all room participants..."
        accentLabel={`${room.category ?? 'Mixed'} · ${room.difficulty ?? 'Mixed'} · ${room.questionCount}Q`}
      />
    );
  }

  const podiumEntries =
    leaderboard.length === 2 ? leaderboard.slice(0, 2) : leaderboard.slice(0, Math.min(3, leaderboard.length));

  return (
    <main className={ui.page}>
      {/* Header Strip */}
      <div className={ui.pageHeader}>
        <div className="flex flex-wrap items-center gap-3.5">
          <div className="inline-flex items-center gap-2.5 rounded-[10px] border border-[#cfc0dc] bg-[#f3edf6] px-3.5 py-2 font-mono text-xl font-extrabold tracking-[0.18em] dark:border-[#43375a] dark:bg-[#211b2d]">
            <span>{room.roomCode}</span>
            <button type="button" className={ui.btnIcon} onClick={copyCode} title="Copy room code">
              <Copy size={14} />
            </button>
          </div>
          <div>
            <div className="flex flex-wrap items-center gap-2">
              <span
                className={`${ui.badgeBase} ${
                  room.status === 'IN_PROGRESS'
                    ? ui.badgeAccent
                    : room.status === 'COMPLETED'
                      ? ui.badgeSuccess
                      : room.status === 'CANCELLED'
                        ? ui.badgeDanger
                        : ui.badgeNeutral
                }`}
              >
                {room.status}
              </span>
              <span className={`${ui.badgeBase} ${ui.badgeNeutral}`}>
                {room.category ?? 'Mixed'} · {room.difficulty ?? 'Mixed'} · {room.questionCount}Q ·{' '}
                {formatDurationLabel(room.durationSeconds)} battle
              </span>
              {socketEnabled && (
                <span
                  className={`${ui.badgeBase} ${
                    wsStatus === 'connected'
                      ? ui.badgeSuccess
                      : wsStatus === 'reconnecting'
                        ? ui.badgeWarn
                        : ui.badgeNeutral
                  }`}
                >
                  {wsStatus === 'connected' ? <Wifi size={12} /> : <WifiOff size={12} />}
                  <span>
                    {wsStatus === 'connected'
                      ? 'STOMP Live'
                      : wsStatus === 'reconnecting'
                        ? 'Reconnecting (30s grace)'
                        : 'Connecting...'}
                  </span>
                </span>
              )}
            </div>
            <div className="mt-1 text-[13px] text-[#5d5368] dark:text-[#afa4be]">
              Host: <strong>{room.hostUsername}</strong> · Flat 100 pts/correct · Continuous battle clock (answers revealed at end)
            </div>
          </div>
        </div>

        <div className="flex flex-wrap gap-2">
          {!isParticipant && room.status === 'WAITING' && (
            <button type="button" className={`${ui.btnBase} ${ui.btnPrimary}`} onClick={handleJoin} disabled={busy}>
              Join This Room
            </button>
          )}
          {isParticipant && isHost && (room.status === 'WAITING' || room.status === 'IN_PROGRESS') && (
            <button
              type="button"
              className={`${ui.btnBase} ${ui.btnSm} ${ui.btnDanger}`}
              onClick={handleCancel}
              disabled={busy}
            >
              <XCircle size={14} />
              <span>Cancel Match</span>
            </button>
          )}
          {isParticipant && (room.status === 'WAITING' || room.status === 'IN_PROGRESS') && (
            <button
              type="button"
              className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`}
              onClick={handleLeave}
              disabled={busy}
            >
              <LogOut size={14} />
              <span>Leave</span>
            </button>
          )}
          {(room.status === 'COMPLETED' || room.status === 'CANCELLED') && (
            <button type="button" className={`${ui.btnBase} ${ui.btnSm} ${ui.btnPrimary}`} onClick={handleLeave} disabled={busy}>
              Back to Hub
            </button>
          )}
        </div>
      </div>

      {wsStatus === 'reconnecting' && (
        <div className={`${ui.alertBase} ${ui.badgeWarn} mb-4`}>
          <span>Connection interrupted — attempting STOMP auto-reconnect inside 30s grace window...</span>
        </div>
      )}

      <div className="grid grid-cols-1 items-start gap-5 lg:grid-cols-[1fr_340px]">
        {/* ── MAIN ARENA STAGE ── */}
        <div className="grid gap-4">
          {room.status === 'WAITING' && (
            <section className={ui.card}>
              <div className={ui.cardHeader}>
                <h2 className={ui.cardTitle}>Waiting Lobby</h2>
                <span className={`${ui.badgeBase} ${ui.badgeNeutral} font-mono`}>
                  {leaderboard.length}/{room.maxPlayers} players
                </span>
              </div>

              <p className="mt-0 mb-4.5 text-sm text-[#5d5368] dark:text-[#afa4be]">
                Share room code <strong className="font-mono">{room.roomCode}</strong>. Battle timer starts at{' '}
                <strong>{formatDurationLabel(room.durationSeconds)}</strong> across{' '}
                <strong>{room.questionCount}</strong> questions — advance at your own pace with <strong>Next</strong>.
              </p>

              {isParticipant && (
                <div className="flex flex-wrap gap-3">
                  {!isHost && (
                    <button
                      type="button"
                      className={`${ui.btnBase} ${me?.ready ? ui.btnSecondary : ui.btnPrimary}`}
                      onClick={handleToggleReady}
                    >
                      <Check size={15} />
                      <span>{me?.ready ? 'Ready (Click to Cancel)' : 'Mark Ready'}</span>
                    </button>
                  )}

                  {isHost && (
                    <button
                      type="button"
                      className={`${ui.btnBase} ${ui.btnPrimary}`}
                      disabled={!allReady || busy}
                      onClick={handleStartMatch}
                    >
                      <Play size={15} />
                      <span>{allReady ? 'Start Match Now' : 'Waiting for >= 2 Ready Players'}</span>
                    </button>
                  )}
                </div>
              )}
            </section>
          )}

          {room.status === 'IN_PROGRESS' && (
            <section className={ui.card}>
              <div className="flex items-center justify-between gap-2.5">
                <span className="font-mono text-[12.5px] font-bold text-[#5d5368] dark:text-[#afa4be]">
                  {room.viewerFinished
                    ? `COMPLETED ALL ${room.questionCount} QUESTIONS`
                    : displayedQuestion
                      ? `QUESTION ${displayedQuestion.questionNumber} / ${displayedQuestion.totalQuestions} · ${displayedQuestion.categoryDisplayName} · ${displayedQuestion.difficulty}`
                      : `LOADING QUESTION...`}
                </span>
                <span
                  className={`${ui.badgeBase} ${
                    remainingSec <= 10 ? ui.badgeDanger : ui.badgeAccent
                  } px-2.5 py-1 font-mono text-sm tabular-nums`}
                >
                  <Clock size={14} /> {formatClock(remainingSec)}
                </span>
              </div>

              <div className="mt-3 mb-4.5 h-1.5 w-full overflow-hidden rounded-full bg-[#f3edf6] dark:bg-[#211b2d]">
                <div
                  className={`h-full transition-[width,background-color] duration-200 ${
                    remainingSec <= 10 ? 'bg-[#b91c1c] dark:bg-red-400' : ui.accentGradient
                  }`}
                  style={{
                    width: `${Math.max(0, Math.min(100, (remainingSec / Math.max(1, room.durationSeconds)) * 100))}%`,
                  }}
                />
              </div>

              {room.viewerFinished ? (
                <div className="grid gap-3 py-4 text-center">
                  <div className="mx-auto grid h-11 w-11 place-items-center rounded-full bg-[#f3edf6] text-[#7c3aed] dark:bg-[#211b2d] dark:text-[#c084fc]">
                    <Hourglass size={20} />
                  </div>
                  <h3 className="m-0 text-lg font-extrabold">All {room.questionCount} questions submitted!</h3>
                  <p className="m-0 text-[13.5px] text-[#5d5368] dark:text-[#afa4be]">
                    Waiting for opponents to finish or for the battle timer ({formatClock(remainingSec)}) to expire.
                    Final scores, rankings, and explanations will appear automatically when the battle ends.
                  </p>
                </div>
              ) : (
                displayedQuestion && (
                  <>
                    <p className="mt-0 mb-4.5 text-[18.5px] leading-[1.45] font-bold tracking-[-0.015em]">
                      {displayedQuestion.questionText}
                    </p>

                    <div className="grid gap-2.5">
                      {OPTIONS.map((opt) => {
                        const text = displayedQuestion[`option${opt}` as keyof BattleQuestionView] as string;
                        const isSelected = (displayedQuestion.selectedOption ?? selectedOption) === opt;

                        return (
                          <button
                            key={opt}
                            type="button"
                            disabled={
                              !isParticipant ||
                              Boolean(displayedQuestion.alreadyAnswered) ||
                              submittingFinal ||
                              remainingSec <= 0
                            }
                            onClick={() => handleOptionSelect(opt)}
                            className={`flex w-full cursor-pointer items-center gap-3 rounded-[10px] border px-3.5 py-3 text-left text-[14.5px] font-medium transition disabled:cursor-default ${
                              isSelected ? ui.optionSelected : ui.optionIdle
                            }`}
                          >
                            <span
                              className={`grid h-7 w-7 shrink-0 place-items-center rounded-md border font-mono text-xs font-bold ${
                                isSelected ? ui.keycapSelected : ui.keycapIdle
                              }`}
                            >
                              {opt}
                            </span>
                            <span>{text}</span>
                          </button>
                        );
                      })}
                    </div>

                    <div className="mt-4.5 flex flex-wrap items-center justify-between gap-3 border-t border-[#e5dced] pt-4 dark:border-[#2e253e]">
                      <div className="text-[13px] text-[#5d5368] dark:text-[#afa4be]">
                        {remainingSec <= 0
                          ? 'Battle time expired — finalizing all scores...'
                          : displayedQuestion.alreadyAnswered
                            ? `Choice ${displayedQuestion.selectedOption} locked in.`
                            : 'Pick an option (A-D / 1-4) and switch anytime — locked once you press Next (Enter).'}
                      </div>

                      <button
                        type="button"
                        className={`${ui.btnBase} ${ui.btnPrimary}`}
                        disabled={
                          (!selectedOption && !displayedQuestion.alreadyAnswered) ||
                          submittingFinal ||
                          remainingSec <= 0
                        }
                        onClick={handleNextClick}
                      >
                        <span>
                          {submittingFinal
                            ? 'Finishing...'
                            : displayedQuestion.questionNumber >= displayedQuestion.totalQuestions
                              ? 'Finish Battle'
                              : 'Next Question'}
                        </span>
                        <ArrowRight size={15} />
                      </button>
                    </div>
                  </>
                )
              )}
            </section>
          )}

          {room.status === 'COMPLETED' && (
            <>
              <section className={ui.card}>
                <div className={ui.cardHeader}>
                  <h2 className={ui.cardTitle}>
                    <Trophy size={19} className="text-[#b45309] dark:text-amber-400" />
                    Match Complete — Winner: {room.winnerUsername}
                  </h2>
                </div>

                {/* Conditional Podium: 2 players -> 1st & 2nd only; >2 players -> 1st, 2nd, 3rd */}
                {podiumEntries.length > 0 && (
                  <div
                    className={`mb-5 grid gap-3 ${
                      podiumEntries.length === 2 ? 'grid-cols-1 sm:grid-cols-2' : 'grid-cols-1 sm:grid-cols-3'
                    }`}
                  >
                    {podiumEntries.map((entry) => {
                      const isMe = entry.username === user?.username;
                      const userTheme = getUserTheme(entry.username);
                      const scoreClass = getScoreBadgeClasses(entry, room.questionCount);
                      return (
                        <div
                          key={entry.username}
                          className={`rounded-[11px] border p-3.5 ${getPodiumCardClasses(entry.rank)} ${
                            isMe ? 'ring-2 ring-[#7c3aed]/50 dark:ring-[#a855f7]/50' : ''
                          }`}
                        >
                          <div className="flex items-center justify-between gap-2">
                            <span className="inline-flex items-center gap-1.5 font-mono text-sm font-extrabold">
                              {renderRankIcon(entry.rank, 17)}
                              <span>{formatOrdinal(entry.rank)}</span>
                            </span>
                            {isMe && <span className={`${ui.badgeBase} ${ui.badgeAccent}`}>You</span>}
                          </div>
                          <div className="mt-2 flex items-center gap-2">
                            <span className={`inline-block h-2.5 w-2.5 rounded-full ${userTheme.dot}`} />
                            <strong className="truncate text-[15px]">{entry.username}</strong>
                          </div>
                          <div className="mt-2.5 flex items-center justify-between gap-2">
                            <span className={`${ui.badgeBase} ${scoreClass} font-mono text-sm font-extrabold tabular-nums`}>
                              {entry.score} pts
                            </span>
                            <span className="font-mono text-xs text-[#5d5368] dark:text-[#afa4be]">
                              {entry.correctAnswers}/{room.questionCount}
                            </span>
                          </div>
                        </div>
                      );
                    })}
                  </div>
                )}

                <div className="overflow-x-auto">
                  <table className="w-full border-collapse text-[13.5px]">
                    <thead>
                      <tr className="border-b border-[#e5dced] text-left text-[11.5px] font-bold tracking-[0.04em] text-[#877a94] uppercase dark:border-[#2e253e] dark:text-[#7c708e]">
                        <th className="px-2.5 py-2.5">Place</th>
                        <th className="px-2.5 py-2.5">Player</th>
                        <th className="px-2.5 py-2.5">Score</th>
                        <th className="px-2.5 py-2.5">Answered</th>
                        <th className="px-2.5 py-2.5">Total Time</th>
                      </tr>
                    </thead>
                    <tbody>
                      {leaderboard.map((entry) => {
                        const isMe = entry.username === user?.username;
                        const userTheme = getUserTheme(entry.username);
                        const scoreClass = getScoreBadgeClasses(entry, room.questionCount);
                        return (
                          <tr
                            key={entry.username}
                            className={`border-b border-[#e5dced] last:border-b-0 dark:border-[#2e253e] ${
                              isMe ? `border-l-4 ${userTheme.borderLeft} bg-[#faf7fb] dark:bg-[#211b2d]/60` : ''
                            }`}
                          >
                            <td className="px-2.5 py-2.5 font-mono font-extrabold">
                              <span className="inline-flex items-center gap-1.5">
                                {renderRankIcon(entry.rank, 15)}
                                <span>{formatOrdinal(entry.rank)}</span>
                              </span>
                            </td>
                            <td className="px-2.5 py-2.5">
                              <span className="inline-flex items-center gap-2">
                                <span className={`inline-block h-2 w-2 rounded-full ${userTheme.dot}`} />
                                <strong>{entry.username}</strong>
                                {isMe && <span className={`${ui.badgeBase} ${userTheme.chip}`}>You</span>}
                              </span>
                            </td>
                            <td className="px-2.5 py-2.5">
                              <span className={`${ui.badgeBase} ${scoreClass} font-mono font-bold tabular-nums`}>
                                {entry.score}
                              </span>
                            </td>
                            <td className="px-2.5 py-2.5 font-mono tabular-nums">
                              {entry.correctAnswers}/{room.questionCount} correct ({entry.answeredCount} answered)
                            </td>
                            <td className="px-2.5 py-2.5 font-mono tabular-nums">{entry.totalResponseTimeMs} ms</td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              </section>

              {room.review.length > 0 && (
                <section className="grid gap-3">
                  <h3 className="m-0 text-base font-extrabold">Your Answers & Explanations</h3>
                  {room.review.map((q) => (
                    <article key={q.questionNumber} className={ui.card}>
                      <div className="mb-2.5 flex items-center justify-between gap-2">
                        <span className="font-mono text-[12.5px] text-[#5d5368] dark:text-[#afa4be]">
                          Question {q.questionNumber} · {q.categoryDisplayName} · {q.difficulty}
                        </span>
                        {q.correct ? (
                          <span className={`${ui.badgeBase} ${ui.badgeSuccess}`}>
                            <CheckCircle2 size={12} /> Correct (+100)
                          </span>
                        ) : !q.answered ? (
                          <span className={`${ui.badgeBase} ${ui.badgeWarn}`}>
                            <Clock size={12} /> Unanswered (Time Expired)
                          </span>
                        ) : (
                          <span className={`${ui.badgeBase} ${ui.badgeDanger}`}>
                            <XCircle size={12} /> Incorrect (+0)
                          </span>
                        )}
                      </div>

                      <p className="mt-0 mb-3 text-[15.5px] leading-[1.45] font-bold">{q.questionText}</p>

                      <div className="grid gap-2">
                        {OPTIONS.map((opt) => {
                          const text = q[`option${opt}` as keyof typeof q] as string;
                          const isCorrectOpt = q.correctOption === opt;
                          const isWrongPick = q.selectedOption === opt && !isCorrectOpt;

                          let optStyle = ui.optionIdle;
                          if (isCorrectOpt) {
                            optStyle = 'border-[#a7f3d0] bg-[#ecfdf5] dark:border-emerald-400/35 dark:bg-emerald-500/15';
                          } else if (isWrongPick) {
                            optStyle = 'border-[#fecaca] bg-[#fef2f2] dark:border-red-400/35 dark:bg-red-500/15';
                          }

                          return (
                            <div
                              key={opt}
                              className={`flex items-center justify-between gap-3 rounded-[9px] border px-3 py-2 text-[13.5px] ${optStyle}`}
                            >
                              <div className="flex items-center gap-2.5">
                                <span className={`grid h-6 w-6 shrink-0 place-items-center rounded border font-mono text-xs font-bold ${ui.keycapIdle}`}>
                                  {opt}
                                </span>
                                <span>{text}</span>
                              </div>
                              {isCorrectOpt && (
                                <span className="font-mono text-[11.5px] font-bold text-[#047857] dark:text-emerald-400">
                                  Correct
                                </span>
                              )}
                              {isWrongPick && (
                                <span className="font-mono text-[11.5px] font-bold text-[#b91c1c] dark:text-red-400">
                                  Your Pick
                                </span>
                              )}
                            </div>
                          );
                        })}
                      </div>

                      <div className={`${ui.alertBase} ${ui.badgeAccent} mt-3`}>
                        <div>
                          <strong>Explanation:</strong> {q.explanation}
                        </div>
                      </div>
                    </article>
                  ))}
                </section>
              )}
            </>
          )}

          {room.status === 'CANCELLED' && (
            <section className={ui.card}>
              <div className={`${ui.alertBase} ${ui.badgeDanger}`}>
                <span>This battle room was cancelled.</span>
              </div>
            </section>
          )}
        </div>

        {/* ── RIGHT RAIL: LIVE STANDINGS & ROOM FEED ── */}
        <aside className="grid gap-4">
          <section className={ui.card}>
            <div className={ui.cardHeader}>
              <h3 className={ui.cardTitle}>
                {room.status === 'COMPLETED' ? 'Final Standings' : 'Live Progress'}
              </h3>
              <span className={`${ui.badgeBase} ${ui.badgeNeutral} font-mono`}>{leaderboard.length}</span>
            </div>

            <div className="grid gap-2">
              {leaderboard.map((entry) => {
                const isMe = entry.username === user?.username;
                const userTheme = getUserTheme(entry.username);
                const scoreClass = getScoreBadgeClasses(entry, room.questionCount);

                return (
                  <div
                    key={entry.username}
                    className={`${ui.rosterRow} ${
                      isMe ? `border-l-4 ${userTheme.borderLeft} bg-[#faf7fb] dark:bg-[#211b2d]/80` : ''
                    }`}
                  >
                    <div className="min-w-0">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <span className="inline-flex items-center gap-1 font-mono text-xs font-bold text-[#5d5368] dark:text-[#afa4be]">
                          {room.status === 'COMPLETED' && renderRankIcon(entry.rank, 13)}
                          <span>{formatOrdinal(entry.rank)}</span>
                        </span>
                        <span
                          className={`inline-block h-[7px] w-[7px] rounded-full ${
                            entry.connected ? 'bg-[#047857] dark:bg-emerald-400' : 'bg-[#b45309] dark:bg-amber-400'
                          }`}
                        />
                        <strong className="truncate text-[13.5px]">{entry.username}</strong>
                        {isMe && <span className={`${ui.badgeBase} ${userTheme.chip}`}>You</span>}
                        {entry.host && <span className={`${ui.badgeBase} ${ui.badgeNeutral}`}>Host</span>}
                      </div>
                      <div className="mt-0.5 text-[11.5px] text-[#5d5368] dark:text-[#afa4be]">
                        {room.status === 'WAITING'
                          ? entry.ready || entry.host
                            ? 'Ready'
                            : 'Not Ready'
                          : room.status === 'IN_PROGRESS'
                            ? entry.finished
                              ? `Finished (${entry.answeredCount}/${room.questionCount})`
                              : `Q${entry.currentQuestionNumber}/${room.questionCount} · ${entry.answeredCount} answered`
                            : `${entry.correctAnswers}/${room.questionCount} correct · ${entry.totalResponseTimeMs} ms`}
                        {!entry.connected && ' · Reconnecting'}
                      </div>
                    </div>

                    {room.status === 'COMPLETED' ? (
                      <div className={`${ui.badgeBase} ${scoreClass} font-mono text-[14px] font-extrabold tabular-nums`}>
                        {entry.score}
                      </div>
                    ) : room.status === 'IN_PROGRESS' ? (
                      <div className={`${ui.badgeBase} ${userTheme.chip} font-mono text-xs font-bold tabular-nums`}>
                        {entry.answeredCount}/{room.questionCount}
                      </div>
                    ) : (
                      <div className="font-mono text-[13px] font-bold text-[#877a94] dark:text-[#7c708e]">0</div>
                    )}
                  </div>
                );
              })}
            </div>
          </section>

          <section className={ui.card}>
            <div className={ui.cardHeader}>
              <h3 className={ui.cardTitle}>Room Activity</h3>
            </div>
            {eventsLog.length === 0 ? (
              <p className="m-0 text-[12.5px] text-[#5d5368] dark:text-[#afa4be]">
                Real-time STOMP room events will appear here.
              </p>
            ) : (
              <div className="grid max-h-[240px] gap-1.5 overflow-y-auto">
                {eventsLog.map((ev) => (
                  <div key={ev.id} className="text-xs leading-[1.4] text-[#5d5368] dark:text-[#afa4be]">
                    <span className={`font-mono font-bold ${ui.accentText}`}>[{ev.type}]</span>{' '}
                    {ev.text}
                  </div>
                ))}
              </div>
            )}
          </section>
        </aside>
      </div>

      <ToastBanner toasts={toasts} onDismiss={(id) => setToasts((prev) => prev.filter((t) => t.id !== id))} />
    </main>
  );
}
