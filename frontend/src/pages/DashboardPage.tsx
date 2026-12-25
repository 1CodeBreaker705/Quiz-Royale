import {
  ArrowRight,
  BookOpen,
  Gauge,
  Plus,
  RefreshCw,
  ShieldCheck,
  Swords,
  Timer,
  Users,
  X,
} from 'lucide-react';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ui } from '../components/ui';
import { useAuth } from '../context/AuthContext';
import { ApiError, battleApi, questionApi } from '../services/api';
import type { BattleRoomStateResponse, Category, CategorySummaryResponse, Difficulty } from '../types/api';

const DIFFICULTIES: Difficulty[] = ['EASY', 'MEDIUM', 'HARD'];
const QUESTION_COUNT_OPTIONS = [5, 10, 15, 20, 25, 30, 40, 50];
const BATTLE_DURATION_OPTIONS = [
  { seconds: 30, label: '30 seconds' },
  { seconds: 60, label: '1 minute' },
  { seconds: 180, label: '3 minutes' },
  { seconds: 300, label: '5 minutes' },
  { seconds: 600, label: '10 minutes' },
  { seconds: 1800, label: '30 minutes' },
];

function formatDurationBadge(seconds: number): string {
  if (seconds < 60) return `${seconds}s`;
  return `${Math.round(seconds / 60)}m`;
}

export function DashboardPage() {
  const { user } = useAuth();
  const navigate = useNavigate();

  const [categories, setCategories] = useState<CategorySummaryResponse[]>([]);
  const [rooms, setRooms] = useState<BattleRoomStateResponse[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [joinCode, setJoinCode] = useState('');
  const [joining, setJoining] = useState(false);

  const [showCreateBattle, setShowCreateBattle] = useState(true);
  const [battleCategory, setBattleCategory] = useState<Category | ''>('DSA');
  const [battleDifficulty, setBattleDifficulty] = useState<Difficulty | ''>('');
  const [battleCount, setBattleCount] = useState(10);
  const [battleDuration, setBattleDuration] = useState(180);
  const [battleMaxPlayers, setBattleMaxPlayers] = useState(4);
  const [creatingBattle, setCreatingBattle] = useState(false);

  const loadArena = useCallback(async () => {
    try {
      setError(null);
      const [cats, roomList] = await Promise.all([questionApi.getCategories(), battleApi.listRooms()]);
      setCategories(cats);
      setRooms(roomList);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to load arena data');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadArena();
  }, [loadArena]);

  const handleJoinCode = async (e: FormEvent) => {
    e.preventDefault();
    const cleaned = joinCode.trim().toUpperCase();
    if (!cleaned) return;
    setJoining(true);
    setError(null);
    try {
      const joined = await battleApi.joinRoom(cleaned);
      navigate(`/battle/${joined.roomCode}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Could not join room');
    } finally {
      setJoining(false);
    }
  };

  const handleCreateBattle = async (e: FormEvent) => {
    e.preventDefault();
    setCreatingBattle(true);
    setError(null);
    try {
      const room = await battleApi.createRoom({
        category: battleCategory === '' ? null : battleCategory,
        difficulty: battleDifficulty === '' ? null : battleDifficulty,
        questionCount: battleCount,
        durationSeconds: battleDuration,
        maxPlayers: battleMaxPlayers,
      });
      navigate(`/battle/${room.roomCode}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.message : 'Failed to create battle room');
    } finally {
      setCreatingBattle(false);
    }
  };

  return (
    <main className={ui.page}>
      <div className={ui.pageHeader}>
        <div>
          <h1 className={ui.pageTitle}>Multiplayer Arena</h1>
          <p className={ui.pageSubtitle}>
            Welcome back, <strong>{user?.username}</strong>. Create a live room or enter a 6-character code to challenge players head-to-head.
          </p>
        </div>
        <div className="flex items-center gap-2">
          <Link to="/practice" className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`}>
            <BookOpen size={14} />
            <span>Go to Solo Practice</span>
          </Link>
          <button
            type="button"
            className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`}
            onClick={loadArena}
            disabled={loading}
          >
            <RefreshCw size={14} />
            <span>Refresh</span>
          </button>
        </div>
      </div>

      {error && (
        <div className={`${ui.alertBase} ${ui.badgeDanger} mb-5`}>
          <span>{error}</span>
        </div>
      )}

      <div className="grid grid-cols-1 items-start gap-5 lg:grid-cols-[1.05fr_1.15fr]">
        {/* ── LEFT COLUMN: JOIN BY CODE & CREATE ROOM ── */}
        <section className={ui.card}>
          <div className={ui.cardHeader}>
            <h2 className={ui.cardTitle}>
              <Swords size={18} className={ui.accentIcon} />
              Join or Host a Match
            </h2>
            <button
              type="button"
              className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`}
              onClick={() => setShowCreateBattle((prev) => !prev)}
            >
              {showCreateBattle ? <X size={14} /> : <Plus size={14} />}
              <span>{showCreateBattle ? 'Hide Builder' : 'Create Room'}</span>
            </button>
          </div>

          <form onSubmit={handleJoinCode} className="flex items-center gap-2.5">
            <input
              className={`${ui.input} text-center font-mono text-base font-bold tracking-[0.22em] uppercase`}
              value={joinCode}
              onChange={(e) => setJoinCode(e.target.value.toUpperCase())}
              placeholder="ROOM CODE"
              maxLength={6}
              aria-label="Enter 6-character room code"
            />
            <button
              type="submit"
              className={`${ui.btnBase} ${ui.btnPrimary}`}
              disabled={joining || joinCode.trim().length < 4}
            >
              <span>{joining ? 'Joining...' : 'Join'}</span>
              <ArrowRight size={15} />
            </button>
          </form>

          {showCreateBattle && (
            <form
              onSubmit={handleCreateBattle}
              className="mt-5 grid gap-3.5 border-t border-[#e5dced] pt-5 dark:border-[#2e253e]"
            >
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
                <label className="flex flex-col gap-1.5">
                  <span className={ui.label}>Subject</span>
                  <select
                    className={ui.input}
                    value={battleCategory}
                    onChange={(e) => setBattleCategory(e.target.value as Category | '')}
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
                    value={battleDifficulty}
                    onChange={(e) => setBattleDifficulty(e.target.value as Difficulty | '')}
                  >
                    <option value="">Mixed Difficulties</option>
                    {DIFFICULTIES.map((d) => (
                      <option key={d} value={d}>
                        {d}
                      </option>
                    ))}
                  </select>
                </label>
              </div>

              <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
                <label className="flex flex-col gap-1.5">
                  <span className={ui.label}>Questions</span>
                  <select
                    className={ui.input}
                    value={battleCount}
                    onChange={(e) => setBattleCount(Number(e.target.value))}
                  >
                    {QUESTION_COUNT_OPTIONS.map((n) => (
                      <option key={n} value={n}>
                        {n} questions
                      </option>
                    ))}
                  </select>
                </label>

                <label className="flex flex-col gap-1.5">
                  <span className={ui.label}>Battle Time Limit</span>
                  <select
                    className={ui.input}
                    value={battleDuration}
                    onChange={(e) => setBattleDuration(Number(e.target.value))}
                  >
                    {BATTLE_DURATION_OPTIONS.map((opt) => (
                      <option key={opt.seconds} value={opt.seconds}>
                        {opt.label}
                      </option>
                    ))}
                  </select>
                </label>

                <label className="flex flex-col gap-1.5">
                  <span className={ui.label}>Max Players</span>
                  <select
                    className={ui.input}
                    value={battleMaxPlayers}
                    onChange={(e) => setBattleMaxPlayers(Number(e.target.value))}
                  >
                    {[2, 4, 8, 16].map((m) => (
                      <option key={m} value={m}>
                        {m} players
                      </option>
                    ))}
                  </select>
                </label>
              </div>

              <button type="submit" className={`${ui.btnBase} ${ui.btnPrimary}`} disabled={creatingBattle}>
                {creatingBattle ? 'Creating Room...' : 'Launch Lobby'}
              </button>
            </form>
          )}
        </section>

        {/* ── RIGHT COLUMN: OPEN LOBBIES & ARENA RULES ── */}
        <div className="grid gap-5">
          <section className={ui.card}>
            <div className={ui.cardHeader}>
              <h2 className={ui.cardTitle}>
                <Users size={17} className={ui.accentIcon} />
                Open Lobbies & Active Matches
              </h2>
              <span className={`${ui.badgeBase} ${ui.badgeNeutral} tabular-nums`}>{rooms.length} visible</span>
            </div>

            {rooms.length === 0 ? (
              <p className="m-0 text-[13.5px] text-[#5d5368] dark:text-[#afa4be]">
                No open lobbies right now. Launch a room in Join or Host a Match and share its 6-character code with opponents.
              </p>
            ) : (
              <div className="grid gap-2.5">
                {rooms.map((room) => {
                  const isMine = room.participants.some((p) => p.username === user?.username);
                  return (
                    <div key={room.roomCode} className={ui.rosterRow}>
                      <div>
                        <div className="flex flex-wrap items-center gap-2">
                          <span className="font-mono font-extrabold tracking-wider">{room.roomCode}</span>
                          <span
                            className={`${ui.badgeBase} ${
                              room.status === 'IN_PROGRESS' ? ui.badgeWarn : ui.badgeAccent
                            }`}
                          >
                            {room.status === 'IN_PROGRESS' ? 'IN PROGRESS' : 'WAITING'}
                          </span>
                          <span className={`${ui.badgeBase} ${ui.badgeNeutral}`}>
                            {room.category ?? 'MIXED'} · {room.questionCount}Q · {formatDurationBadge(room.durationSeconds)}
                          </span>
                        </div>
                        <div className="mt-0.5 text-[12.5px] text-[#5d5368] dark:text-[#afa4be]">
                          Host: <strong>{room.hostUsername}</strong> ·{' '}
                          <span className="tabular-nums">
                            {room.participants.length}/{room.maxPlayers} players
                          </span>
                        </div>
                      </div>
                      <button
                        type="button"
                        className={`${ui.btnBase} ${ui.btnSm} ${ui.btnSecondary}`}
                        onClick={async () => {
                          try {
                            await battleApi.joinRoom(room.roomCode);
                            navigate(`/battle/${room.roomCode}`);
                          } catch (err) {
                            setError(err instanceof ApiError ? err.message : 'Unable to enter room');
                          }
                        }}
                      >
                        {isMine ? 'Rejoin' : 'Join'}
                      </button>
                    </div>
                  );
                })}
              </div>
            )}
          </section>

          <section className={ui.card}>
            <div className={ui.cardHeader}>
              <h2 className={ui.cardTitle}>
                <Gauge size={17} className={ui.accentIcon} />
                How Battle Mode Works
              </h2>
            </div>

            <div className="grid gap-2.5 text-[13.5px]">
              <div className="flex items-start gap-2.5 rounded-lg border border-[#e5dced] bg-[#faf7fb] p-3 dark:border-[#2e253e] dark:bg-[#0f0c14]">
                <Timer size={16} className={`mt-0.5 shrink-0 ${ui.accentIcon}`} />
                <div>
                  <strong>Self-Paced Battle Clock:</strong> Set a continuous match timer (<span className="font-mono font-semibold">30s–30m</span>) and advance by clicking <strong>Next</strong>. Each correct answer awards <span className="font-mono font-semibold">+100</span> pts (ties break by fastest total time), and all scores & explanations unlock when the battle ends.
                </div>
              </div>

              <div className="flex items-start gap-2.5 rounded-lg border border-[#e5dced] bg-[#faf7fb] p-3 dark:border-[#2e253e] dark:bg-[#0f0c14]">
                <ShieldCheck size={16} className={`mt-0.5 shrink-0 ${ui.accentIcon}`} />
                <div>
                  <strong>Disconnect Grace Window:</strong> If your connection drops mid-match, you have{' '}
                  <span className="font-mono font-semibold">30s</span> to rejoin and keep your score and question progress.
                </div>
              </div>
            </div>
          </section>
        </div>
      </div>
    </main>
  );
}
