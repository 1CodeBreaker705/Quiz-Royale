import { ArrowLeft, ArrowRight, BookOpen, CheckCircle2, Clock, Layers, Play, RotateCcw, XCircle } from 'lucide-react';
import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { MatchCountdownOverlay, useLaunchCountdown } from '../components/MatchCountdownOverlay';
import { ui } from '../components/ui';
import { useAuth } from '../context/AuthContext';
import { ApiError, practiceApi, questionApi } from '../services/api';
import { getSeenQuestionIds, recordSeenQuestionIds } from '../services/seenQuestions';
import { useQuizHotkeys, useSerializedStepQueue } from '../services/useQuizControls';
import type {
  Category,
  CategoryStatsResponse,
  CategorySummaryResponse,
  Difficulty,
  OptionChoice,
  PracticeMode,
  PracticeSessionResponse,
} from '../types/api';

const OPTIONS: OptionChoice[] = ['A', 'B', 'C', 'D'];
const DIFFICULTIES: Difficulty[] = ['EASY', 'MEDIUM', 'HARD'];
const PRACTICE_DURATION_OPTIONS = [
  { seconds: 30, label: '30 seconds' },
  { seconds: 60, label: '1 minute' },
  { seconds: 180, label: '3 minutes' },
  { seconds: 300, label: '5 minutes' },
  { seconds: 600, label: '10 minutes' },
  { seconds: 1800, label: '30 minutes' },
];

function formatClock(totalSeconds: number): string {
  const mins = Math.floor(totalSeconds / 60);
  const secs = totalSeconds % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

function getScoreBadgeClasses(score: number, totalQuestions: number): string {
  const ratio = totalQuestions > 0 ? score / totalQuestions : 0;
  if (ratio >= 0.75) {
    return 'border-[#a7f3d0] bg-[#ecfdf5] text-[#047857] dark:border-emerald-400/35 dark:bg-emerald-500/15 dark:text-emerald-300';
  }
  if (ratio >= 0.4) {
    return 'border-[#ddd6fe] bg-[#f5f3ff] text-[#6d28d9] dark:border-purple-400/35 dark:bg-purple-500/15 dark:text-purple-300';
  }
  if (score > 0) {
    return 'border-[#fde68a] bg-[#fffbeb] text-[#b45309] dark:border-amber-400/35 dark:bg-amber-500/15 dark:text-amber-300';
  }
  return 'border-[#fecaca] bg-[#fef2f2] text-[#b91c1c] dark:border-red-400/35 dark:bg-red-500/15 dark:text-red-300';
}

export function PracticePage() {
  const { sessionId } = useParams<{ sessionId?: string }>();
  const navigate = useNavigate();
  const { user } = useAuth();

  const [categories, setCategories] = useState<CategorySummaryResponse[]>([]);
  const [stats, setStats] = useState<CategoryStatsResponse[]>([]);
  const [category, setCategory] = useState<Category | ''>('DSA');
  const [difficulty, setDifficulty] = useState<Difficulty | ''>('');
  const [mode, setMode] = useState<PracticeMode>('TIMED');
  const [questionCount, setQuestionCount] = useState(10);
  const [durationSeconds, setDurationSeconds] = useState(180);

  const [session, setSession] = useState<PracticeSessionResponse | null>(null);
  const [displayIndex, setDisplayIndex] = useState<number>(0);
  const [selected, setSelected] = useState<OptionChoice | null>(null);
  const [remainingSec, setRemainingSec] = useState<number>(0);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [launchingLabel, setLaunchingLabel] = useState<string | null>(null);
  const [submittingFinal, setSubmittingFinal] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const { countdown, startCountdown, cancelCountdown } = useLaunchCountdown();
  const { resetQueue, getGeneration, awaitQueue, enqueueStep } = useSerializedStepQueue();

  const loadLauncher = useCallback(async () => {
    setLoading(true);
    try {
      const [cats, userStats] = await Promise.all([questionApi.getCategories(), practiceApi.getStats()]);
      setCategories(cats);
      setStats(userStats);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load practice hub');
    } finally {
      setLoading(false);
    }
  }, []);

  const statsMap = useMemo(() => {
    const map = new Map<Category, CategoryStatsResponse>();
    stats.forEach((s) => map.set(s.category, s));
    return map;
  }, [stats]);

  const applyAuthoritativeSession = useCallback(
    (res: PracticeSessionResponse) => {
      resetQueue();
      setSubmittingFinal(false);
      setSession(res);
      setDisplayIndex(res.currentQuestionIndex);
      const activeQ = res.questions?.[res.currentQuestionIndex] ?? res.currentQuestion;
      setSelected(activeQ?.selectedOption ?? null);
      if (res.remainingSeconds != null) {
        setRemainingSec(res.remainingSeconds);
      }
      if (res.status === 'IN_PROGRESS' && res.questions && res.questions.length > 0) {
        recordSeenQuestionIds(
          user?.id,
          res.category,
          res.difficulty,
          res.questions.map((q) => q.questionId),
          `p:${res.sessionId}`
        );
      }
    },
    [resetQueue, user?.id]
  );

  const loadSession = useCallback(
    async (id: number) => {
      setLoading(true);
      setError(null);
      try {
        const res = await practiceApi.getSession(id);
        applyAuthoritativeSession(res);
      } catch (err) {
        setError(err instanceof ApiError ? err.message : 'Failed to load practice session');
      } finally {
        setLoading(false);
      }
    },
    [applyAuthoritativeSession]
  );

  useEffect(() => {
    if (sessionId) {
      loadSession(Number(sessionId));
    } else {
      resetQueue();
      setSubmittingFinal(false);
      setSession(null);
      setDisplayIndex(0);
      setSelected(null);
      loadLauncher();
    }
  }, [sessionId, loadSession, loadLauncher, resetQueue]);

  // Continuous whole-session timer for TIMED practice; auto-finalizes at 00:00
  useEffect(() => {
    if (!session || session.status !== 'IN_PROGRESS' || session.mode !== 'TIMED' || !session.sessionDeadline) {
      return;
    }
    let finalized = false;
    const deadlineMs = new Date(session.sessionDeadline).getTime();
    const targetSessionId = session.sessionId;
    const update = () => {
      const diffMs = deadlineMs - Date.now();
      const rawSec = Math.max(0, Math.ceil(diffMs / 1000));
      const nextSec = session.durationSeconds !== null ? Math.min(session.durationSeconds, rawSec) : rawSec;
      setRemainingSec(nextSec);
      if (diffMs <= 0 && !finalized) {
        finalized = true;
        window.setTimeout(async () => {
          try {
            await awaitQueue();
            const updated = await practiceApi.getSession(targetSessionId);
            applyAuthoritativeSession(updated);
          } catch {
            // ignore transient timeout refresh error
          }
        }, 350);
      }
    };
    update();
    const timer = window.setInterval(update, 250);
    return () => window.clearInterval(timer);
  }, [session?.sessionId, session?.status, session?.mode, session?.sessionDeadline, awaitQueue, applyAuthoritativeSession]);

  const questionPool = useMemo(() => {
    if (!session) return [];
    if (session.questions && session.questions.length > 0) return session.questions;
    return session.currentQuestion ? [session.currentQuestion] : [];
  }, [session]);

  const activeQuestion = questionPool[displayIndex] ?? session?.currentQuestion ?? null;

  const handleSelectOption = useCallback(
    (opt: OptionChoice) => {
      if (!session || session.status !== 'IN_PROGRESS' || submittingFinal || activeQuestion?.answered) return;
      setSelected(opt);
    },
    [session, submittingFinal, activeQuestion?.answered]
  );

  const handleNext = useCallback(async () => {
    if (!session || session.status !== 'IN_PROGRESS' || submittingFinal || !activeQuestion) return;
    if (!activeQuestion.answered && !selected) return;

    const targetSessionId = session.sessionId;
    const choiceToSend = activeQuestion.answered ? undefined : (selected ?? undefined);
    const totalCount = session.totalQuestions || questionPool.length;
    const canAdvanceImmediately = displayIndex + 1 < totalCount && displayIndex + 1 < questionPool.length;

    if (canAdvanceImmediately) {
      const nextIdx = displayIndex + 1;
      const nextPrompt = questionPool[nextIdx];
      setDisplayIndex(nextIdx);
      setSelected(nextPrompt?.selectedOption ?? null);
      setError(null);

      enqueueStep(() => practiceApi.nextQuestion(targetSessionId, choiceToSend), {
        onSuccess: (updated) => {
          if (updated.status === 'COMPLETED') {
            setSession(updated);
            setSelected(null);
            return true;
          }
          setSession(updated);
          return false;
        },
        onFailure: async (err) => {
          setError(err instanceof ApiError ? err.message : 'Unable to save answer — syncing current question');
          try {
            const recovered = await practiceApi.getSession(targetSessionId);
            applyAuthoritativeSession(recovered);
          } catch {
            // keep error banner
          }
        },
      });
      return;
    }

    const generation = getGeneration();
    setSubmittingFinal(true);
    setError(null);
    try {
      await awaitQueue();
      if (getGeneration() !== generation) return;
      const next = await practiceApi.nextQuestion(targetSessionId, choiceToSend);
      applyAuthoritativeSession(next);
    } catch (err) {
      if (getGeneration() !== generation) return;
      setError(err instanceof ApiError ? err.message : 'Unable to advance to next question');
      try {
        const recovered = await practiceApi.getSession(targetSessionId);
        applyAuthoritativeSession(recovered);
      } catch {
        // ignore
      }
    } finally {
      setSubmittingFinal(false);
    }
  }, [
    session,
    submittingFinal,
    activeQuestion,
    selected,
    questionPool,
    displayIndex,
    enqueueStep,
    applyAuthoritativeSession,
    getGeneration,
    awaitQueue,
  ]);

  useQuizHotkeys({
    enabled: Boolean(session && session.status === 'IN_PROGRESS' && !submittingFinal && activeQuestion),
    canNext: Boolean((selected || activeQuestion?.answered) && !submittingFinal),
    onSelect: handleSelectOption,
    onNext: handleNext,
  });

  const handleStart = async (overrideCat?: Category | '', overrideCount?: number) => {
    setBusy(true);
    setError(null);
    const chosenCat = overrideCat !== undefined ? overrideCat : category;
    const effectiveCategory = chosenCat === '' ? null : chosenCat;
    const effectiveDifficulty = overrideCat !== undefined ? null : (difficulty === '' ? null : difficulty);
    const effectiveCount = overrideCount ?? questionCount;
    const excludeQuestionIds = getSeenQuestionIds(user?.id, effectiveCategory, effectiveDifficulty);
    setLaunchingLabel(`${effectiveCategory ?? 'Mixed'} · ${effectiveDifficulty ?? 'All Levels'} · ${effectiveCount}Q`);
    try {
      const [created] = await Promise.all([
        practiceApi.start({
          category: effectiveCategory,
          difficulty: effectiveDifficulty,
          questionCount: effectiveCount,
          mode,
          durationSeconds: mode === 'TIMED' ? durationSeconds : null,
          excludeQuestionIds: excludeQuestionIds.length > 0 ? excludeQuestionIds : undefined,
        }),
        startCountdown(),
      ]);
      navigate(`/practice/${created.sessionId}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not start practice session');
    } finally {
      cancelCountdown();
      setLaunchingLabel(null);
      setBusy(false);
    }
  };

  if (launchingLabel) {
    return (
      <MatchCountdownOverlay
        count={countdown ?? 1}
        title="Launching Practice Session"
        subtitle="Selecting fresh non-repeating questions and preparing your session..."
        accentLabel={launchingLabel}
      />
    );
  }

  if (loading) {
    return (
      <main className={ui.page}>
        <div className={ui.card}>Loading practice environment...</div>
      </main>
    );
  }

  if (sessionId && !session) {
    return (
      <main className={ui.pageNarrow}>
        <div className={`${ui.alertBase} ${ui.badgeDanger} mb-4`}>
          <span>{error || 'Practice session not found'}</span>
        </div>
        <Link to="/practice" className={`${ui.btnBase} ${ui.btnSecondary}`}>
          <ArrowLeft size={14} />
          <span>Back to Practice Hub</span>
        </Link>
      </main>
    );
  }

  if (!sessionId || !session) {
    return (
      <main className={ui.page}>
        <div className={ui.pageHeader}>
          <div>
            <h1 className={ui.pageTitle}>Solo Practice & CS Question Bank</h1>
            <p className={ui.pageSubtitle}>
              Self-paced practice matching Battle rules: right/wrong & full explanations unlock once your session ends.
            </p>
          </div>
          <Link to="/" className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`}>
            <ArrowLeft size={14} />
            <span>Back to Arena</span>
          </Link>
        </div>

        {error && (
          <div className={`${ui.alertBase} ${ui.badgeDanger} mb-5`}>
            <span>{error}</span>
          </div>
        )}

        <div className="grid grid-cols-1 items-start gap-5 lg:grid-cols-[0.95fr_1.35fr]">
          {/* ── LEFT COLUMN: SOLO PRACTICE LAUNCHER ── */}
          <section className={`${ui.card} grid gap-4`}>
            <div className={ui.cardHeader}>
              <h2 className={ui.cardTitle}>
                <BookOpen size={18} className={ui.accentIcon} />
                Solo Practice Launcher
              </h2>
            </div>

            <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
              <label className="flex flex-col gap-1.5">
                <span className={ui.label}>Subject</span>
                <select
                  className={ui.input}
                  value={category}
                  onChange={(e) => setCategory(e.target.value as Category | '')}
                >
                  <option value="">Mixed (All Subjects)</option>
                  {categories.map((c) => (
                    <option key={c.category} value={c.category}>
                      {c.displayName} ({c.totalQuestions})
                    </option>
                  ))}
                </select>
              </label>

              <label className="flex flex-col gap-1.5">
                <span className={ui.label}>Difficulty</span>
                <select
                  className={ui.input}
                  value={difficulty}
                  onChange={(e) => setDifficulty(e.target.value as Difficulty | '')}
                >
                  <option value="">All Levels</option>
                  {DIFFICULTIES.map((d) => (
                    <option key={d} value={d}>
                      {d}
                    </option>
                  ))}
                </select>
              </label>
            </div>

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-[1.35fr_1fr_1fr]">
              <div className="flex flex-col gap-1.5">
                <span className={ui.label}>Mode</span>
                <div className="flex flex-nowrap gap-1.5">
                  {(['TIMED', 'UNTIMED'] as PracticeMode[]).map((m) => (
                    <button
                      key={m}
                      type="button"
                      onClick={() => setMode(m)}
                      className={`cursor-pointer rounded-[7px] border px-2.5 py-1.5 text-[12.5px] font-semibold transition ${
                        mode === m
                          ? ui.badgeAccent
                          : 'border-[#e5dced] bg-[#f3edf6] text-[#5d5368] hover:border-[#cfc0dc] dark:border-[#2e253e] dark:bg-[#211b2d] dark:text-[#afa4be]'
                      }`}
                    >
                      {m}
                    </button>
                  ))}
                </div>
              </div>

              <label className="flex flex-col gap-1.5">
                <span className={ui.label}>Questions</span>
                <select
                  className={ui.input}
                  value={questionCount}
                  onChange={(e) => setQuestionCount(Number(e.target.value))}
                >
                  {[3, 5, 10, 15, 20, 25, 30, 40, 50].map((n) => (
                    <option key={n} value={n}>
                      {n} questions
                    </option>
                  ))}
                </select>
              </label>

              <label className="flex flex-col gap-1.5">
                <span className={ui.label}>Time Limit</span>
                <select
                  className={ui.input}
                  value={durationSeconds}
                  onChange={(e) => setDurationSeconds(Number(e.target.value))}
                  disabled={mode === 'UNTIMED'}
                >
                  {PRACTICE_DURATION_OPTIONS.map((opt) => (
                    <option key={opt.seconds} value={opt.seconds}>
                      {opt.label}
                    </option>
                  ))}
                </select>
              </label>
            </div>

            <p className="m-0 text-xs text-[#5d5368] dark:text-[#afa4be]">
              {mode === 'TIMED'
                ? 'One continuous timer runs for the whole session. Scores & explanations unlock once you finish or time runs out.'
                : 'Take as long as you need. Pick each answer, click Next Question, and review all answers & explanations at the end.'}
            </p>

            <button
              type="button"
              className={`${ui.btnBase} ${ui.btnPrimary}`}
              disabled={busy}
              onClick={() => handleStart()}
            >
              <Play size={15} />
              <span>{busy ? 'Creating Session...' : 'Begin Practice Session'}</span>
            </button>
          </section>

          {/* ── RIGHT COLUMN: CS QUESTION BANK & MASTERY ── */}
          <section className={ui.card}>
            <div className={ui.cardHeader}>
              <h2 className={ui.cardTitle}>
                <Layers size={17} className={ui.accentIcon} />
                CS Question Bank & Mastery
              </h2>
              <span className={`${ui.badgeBase} ${ui.badgeNeutral} tabular-nums`}>
                {categories.reduce((acc, c) => acc + c.totalQuestions, 0)} questions
              </span>
            </div>

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              {categories.map((cat) => {
                const st = statsMap.get(cat.category);
                const acc = st ? st.accuracyPercentage : 0;
                const answered = st ? st.answeredCount : 0;
                const quickCount = Math.min(5, cat.totalQuestions);

                return (
                  <div
                    key={cat.category}
                    className="flex flex-col gap-2.5 rounded-[10px] border border-[#e5dced] bg-[#faf7fb] p-3.5 dark:border-[#2e253e] dark:bg-[#0f0c14]"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <strong className="text-[14.5px]">{cat.displayName}</strong>
                      <span className="font-mono text-xs text-[#5d5368] dark:text-[#afa4be]">
                        {cat.totalQuestions} Q
                      </span>
                    </div>

                    <div className="flex flex-wrap gap-1.5">
                      <span className={`${ui.badgeBase} ${ui.badgeSuccess}`}>E {cat.easyCount}</span>
                      <span className={`${ui.badgeBase} ${ui.badgeWarn}`}>M {cat.mediumCount}</span>
                      <span className={`${ui.badgeBase} ${ui.badgeDanger}`}>H {cat.hardCount}</span>
                    </div>

                    <div>
                      <div className="mb-1.5 flex justify-between text-xs text-[#5d5368] dark:text-[#afa4be]">
                        <span>
                          Practiced: <strong className="font-mono">{answered}</strong>
                        </span>
                        <span className="font-mono">{acc}% accuracy</span>
                      </div>
                      <div className="h-[5px] w-full overflow-hidden rounded-full bg-[#e5dced] dark:bg-[#2e253e]">
                        <div
                          className={`h-full rounded-full ${ui.accentGradient}`}
                          style={{ width: `${Math.min(100, acc)}%` }}
                        />
                      </div>
                    </div>

                    <button
                      type="button"
                      className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`}
                      disabled={quickCount === 0 || busy}
                      onClick={() => handleStart(cat.category, quickCount)}
                    >
                      Quick Drill ({quickCount}Q)
                    </button>
                  </div>
                );
              })}
            </div>
          </section>
        </div>
      </main>
    );
  }

  if (session.status === 'COMPLETED') {
    const scoreBadgeClass = getScoreBadgeClasses(session.score, session.totalQuestions);
    return (
      <main className={ui.pageNarrow}>
        <div className={ui.pageHeader}>
          <div>
            <h1 className={ui.pageTitle}>Practice Complete</h1>
            <p className={ui.pageSubtitle}>
              {session.category ?? 'Mixed'} · {session.mode} Practice Review ({session.answeredCount}/
              {session.totalQuestions} answered)
            </p>
          </div>
          <div className="flex gap-2">
            <button
              type="button"
              className={`${ui.btnBase} ${ui.btnSm} ${ui.btnPrimary}`}
              onClick={() => navigate('/practice')}
            >
              <RotateCcw size={14} />
              <span>New Session</span>
            </button>
            <Link to="/" className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`}>
              Back to Arena
            </Link>
          </div>
        </div>

        <div className={`${ui.card} mb-5`}>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
            <div>
              <div className={ui.label}>Final Score</div>
              <div className="mt-1.5">
                <span className={`${ui.badgeBase} ${scoreBadgeClass} px-3 py-1 font-mono text-2xl font-extrabold tabular-nums`}>
                  {session.score} / {session.totalQuestions}
                </span>
              </div>
            </div>
            <div>
              <div className={ui.label}>Accuracy</div>
              <div className={`mt-1 font-mono text-[28px] font-extrabold tabular-nums ${ui.accentText}`}>
                {session.accuracyPercentage}%
              </div>
            </div>
            <div>
              <div className={ui.label}>Status</div>
              <div className="mt-2">
                <span className={`${ui.badgeBase} ${ui.badgeSuccess}`}>COMPLETED</span>
              </div>
            </div>
          </div>
        </div>

        <div className="grid gap-3">
          <h2 className="m-0 text-base font-extrabold">Your Answers & Explanations</h2>
          {session.review.map((q) => (
            <article key={q.questionNumber} className={ui.card}>
              <div className="mb-2.5 flex items-center justify-between gap-2">
                <span className="font-mono text-[12.5px] text-[#5d5368] dark:text-[#afa4be]">
                  Question {q.questionNumber} · {q.categoryDisplayName} · {q.difficulty}
                </span>
                {q.correct ? (
                  <span className={`${ui.badgeBase} ${ui.badgeSuccess}`}>
                    <CheckCircle2 size={12} /> Correct (+1)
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

              <h3 className="mt-0 mb-3 text-[15.5px] leading-[1.45] font-bold">{q.questionText}</h3>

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
        </div>
      </main>
    );
  }

  const q = activeQuestion;
  const totalSec = session.durationSeconds || 180;
  const timerPct = session.mode === 'TIMED' ? Math.max(0, Math.min(100, (remainingSec / totalSec) * 100)) : 100;
  const hasMoreQuestions = displayIndex + 1 < (session.totalQuestions || questionPool.length);

  return (
    <main className={ui.pageNarrow}>
      <div className={`${ui.pageHeader} mb-3.5`}>
        <div>
          <span className="font-mono text-[12.5px] text-[#5d5368] dark:text-[#afa4be]">
            Question {q?.questionNumber} of {session.totalQuestions} · {q?.categoryDisplayName} · {q?.difficulty}
          </span>
          <h1 className={`${ui.pageTitle} mt-0.5`}>{session.mode === 'TIMED' ? 'Timed Practice' : 'Untimed Study'}</h1>
        </div>

        <div className="flex items-center gap-2.5">
          {session.mode === 'TIMED' && (
            <span
              className={`${ui.badgeBase} ${
                remainingSec <= 10 ? ui.badgeDanger : ui.badgeAccent
              } px-2.5 py-1 font-mono text-sm tabular-nums`}
            >
              <Clock size={14} /> {formatClock(remainingSec)}
            </span>
          )}
          <span className={`${ui.badgeBase} ${ui.badgeNeutral} px-2.5 py-1 font-mono text-[12.5px]`}>
            Score unlocks at end
          </span>
        </div>
      </div>

      {session.mode === 'TIMED' && (
        <div className="mt-3 mb-4.5 h-1.5 w-full overflow-hidden rounded-full bg-[#f3edf6] dark:bg-[#211b2d]">
          <div
            className={`h-full transition-[width,background-color] duration-200 ${
              remainingSec <= 10 ? 'bg-[#b91c1c] dark:bg-red-400' : ui.accentGradient
            }`}
            style={{ width: `${timerPct}%` }}
          />
        </div>
      )}

      {error && (
        <div className={`${ui.alertBase} ${ui.badgeDanger} mb-3.5`}>
          <span>{error}</span>
        </div>
      )}

      {q && (
        <section className={ui.card}>
          <p className="mt-0 mb-4.5 text-[18.5px] leading-[1.45] font-bold tracking-[-0.015em]">{q.questionText}</p>

          <div className="grid gap-2.5">
            {OPTIONS.map((opt) => {
              const text = q[`option${opt}` as keyof typeof q] as string;
              const isSelected = selected === opt;

              return (
                <button
                  key={opt}
                  type="button"
                  disabled={submittingFinal || Boolean(q.answered)}
                  onClick={() => handleSelectOption(opt)}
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

          <div className="mt-5 flex flex-wrap items-center justify-between gap-3">
            <span className="text-xs text-[#877a94] dark:text-[#7c708e]">
              Pick an option (<span className="font-mono">A-D</span> / <span className="font-mono">1-4</span>) and
              switch anytime — locked once you press Next (<span className="font-mono">Enter</span>).
            </span>
            <button
              type="button"
              className={`${ui.btnBase} ${ui.btnPrimary}`}
              disabled={(!selected && !q.answered) || submittingFinal}
              onClick={handleNext}
            >
              <span>
                {submittingFinal ? 'Finishing...' : hasMoreQuestions ? 'Next Question' : 'Finish & View Review'}
              </span>
              <ArrowRight size={15} />
            </button>
          </div>
        </section>
      )}
    </main>
  );
}
