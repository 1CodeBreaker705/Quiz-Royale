import { BookOpen, CheckCircle2, Circle, Clock, Eye, EyeOff, Moon, Sun, Swords } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { ui } from '../components/ui';
import { useAuth } from '../context/AuthContext';
import { useTheme } from '../context/ThemeContext';
import { ApiError } from '../services/api';

function getPasswordChecks(password: string, username: string) {
  const trimmedUser = username.trim().toLowerCase();
  const checks = [
    { label: '8–128 characters', passed: password.length >= 8 && password.length <= 128 },
    { label: 'Uppercase & lowercase (A-Z, a-z)', passed: /[A-Z]/.test(password) && /[a-z]/.test(password) },
    { label: 'At least one number (0-9)', passed: /\d/.test(password) },
    { label: 'At least one special character (!@#$...)', passed: /[^A-Za-z0-9\s]/.test(password) },
    { label: 'No spaces', passed: password.length > 0 && !/\s/.test(password) },
  ];
  const avoidsUsername =
    trimmedUser.length < 3 || !password.toLowerCase().includes(trimmedUser);
  return {
    checks,
    avoidsUsername,
    allValid: checks.every((c) => c.passed) && avoidsUsername,
  };
}

export function AuthPage() {
  const { login, register } = useAuth();
  const { theme, toggleTheme } = useTheme();
  const navigate = useNavigate();

  const [portal, setPortal] = useState<'user' | 'admin'>('user');
  const [userAction, setUserAction] = useState<'login' | 'register'>('login');
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [usernameOrEmail, setUsernameOrEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const isRegister = portal === 'user' && userAction === 'register';
  const passwordStatus = getPasswordChecks(password, username);

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setError(null);
    setFieldErrors({});

    if (isRegister && !passwordStatus.allValid) {
      const msg = !passwordStatus.avoidsUsername
        ? 'Password cannot contain your username'
        : 'Password must be 8-128 characters with uppercase, lowercase, a number, a special character, and no spaces';
      setError('Validation failed');
      setFieldErrors({ password: msg });
      return;
    }

    setSubmitting(true);

    try {
      if (portal === 'admin') {
        await login(usernameOrEmail, password, 'ADMIN');
      } else if (userAction === 'login') {
        await login(usernameOrEmail, password, 'PLAYER');
      } else {
        await register(username, email, password);
      }
      navigate('/');
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.message);
        if (err.fieldErrors) setFieldErrors(err.fieldErrors);
      } else {
        setError('Unable to reach Quiz Royale backend');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="grid min-h-screen grid-cols-1 bg-[#faf7fb] lg:grid-cols-[1.1fr_0.9fr] dark:bg-[#0f0c14]">
      <section className="hidden flex-col justify-between border-r border-[#e5dced] bg-white px-14 py-12 lg:flex dark:border-[#2e253e] dark:bg-[#171320]">
        <div className="flex items-center justify-between">
          <div className="flex items-center gap-2.5 text-base font-extrabold tracking-tight">
            <span className={`grid h-[30px] w-[30px] place-items-center rounded-lg ${ui.accentGradient} text-white`}>
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4">
                <polygon points="12 2 20 8.5 17 21 7 21 4 8.5 12 2" />
                <path d="M9 12l2 2 4-4" />
              </svg>
            </span>
            <span>Quiz Royale</span>
          </div>
          <span className={`${ui.badgeBase} ${ui.badgeNeutral} font-mono`}>CS ARENA v1.0</span>
        </div>

        <div className="max-w-[520px]">
          <h1 className="mt-6 mb-3 text-[clamp(28px,3.6vw,40px)] leading-[1.12] font-extrabold tracking-[-0.03em]">
            Sharpen core CS fundamentals solo or head-to-head.
          </h1>
          <p className="m-0 text-[15px] text-[#5d5368] dark:text-[#afa4be]">
            Practice and battle across DSA, Java, Python, C++, OOPS, DBMS, Operating Systems, Computer Networks, and System Design —
            scored with server-authoritative timers and live STOMP multiplayer rooms.
          </p>

          <div className="mt-7 grid gap-3.5">
            <div className="flex items-start gap-3 rounded-[10px] border border-[#e5dced] bg-[#faf7fb] px-3.5 py-3 dark:border-[#2e253e] dark:bg-[#0f0c14]">
              <Swords size={18} className={`mt-0.5 shrink-0 ${ui.accentIcon}`} />
              <div>
                <div className="text-sm font-bold">Real-Time Multiplayer Rooms</div>
                <div className="text-[13px] text-[#5d5368] dark:text-[#afa4be]">
                  Join by 6-character code, move at your own pace with Next, play with 30s–30m battle timers, and survive drops with a 30s grace window.
                </div>
              </div>
            </div>

            <div className="flex items-start gap-3 rounded-[10px] border border-[#e5dced] bg-[#faf7fb] px-3.5 py-3 dark:border-[#2e253e] dark:bg-[#0f0c14]">
              <BookOpen size={18} className={`mt-0.5 shrink-0 ${ui.accentIcon}`} />
              <div>
                <div className="text-sm font-bold">Timed & Untimed Practice</div>
                <div className="text-[13px] text-[#5d5368] dark:text-[#afa4be]">
                  Track per-subject accuracy across all nine domains with right/wrong answers and explanations revealed at session end.
                </div>
              </div>
            </div>

            <div className="flex items-start gap-3 rounded-[10px] border border-[#e5dced] bg-[#faf7fb] px-3.5 py-3 dark:border-[#2e253e] dark:bg-[#0f0c14]">
              <Clock size={18} className={`mt-0.5 shrink-0 ${ui.accentIcon}`} />
              <div>
                <div className="text-sm font-bold">Server-Verified Scoring</div>
                <div className="text-[13px] text-[#5d5368] dark:text-[#afa4be]">
                  Correct options, explanations, and scores stay hidden on the server until completion.
                </div>
              </div>
            </div>
          </div>
        </div>

        <div className="flex flex-wrap gap-4 text-[12.5px] text-[#877a94] dark:text-[#7c708e]">
          <span>Spring Boot 4.2 + Java 25</span>
          <span>•</span>
          <span>JWT + STOMP WebSockets</span>
          <span>•</span>
          <span>H2 Dev / PostgreSQL Prod</span>
        </div>
      </section>

      <section className="flex items-center justify-center px-6 py-9">
        <div className="w-full max-w-[420px] rounded-[14px] border border-[#e5dced] bg-white p-7 shadow-[0_6px_20px_rgba(24,19,29,0.06)] dark:border-[#2e253e] dark:bg-[#171320] dark:shadow-[0_8px_24px_rgba(0,0,0,0.4)]">
          <div className="mb-4.5 flex items-center justify-between">
            <div>
              <h2 className="m-0 text-xl font-extrabold">
                {portal === 'admin' ? 'Admin sign in' : isRegister ? 'Create user account' : 'User sign in'}
              </h2>
              <p className="mt-0.5 mb-0 text-[13px] text-[#5d5368] dark:text-[#afa4be]">
                {portal === 'admin'
                  ? 'Authorized admins only. Accounts are provisioned via environment config.'
                  : isRegister
                    ? 'Pick a unique handle and start playing.'
                    : 'Enter your credentials to enter the arena.'}
              </p>
            </div>
            <button
              type="button"
              className={ui.btnIcon}
              onClick={toggleTheme}
              title={`Switch to ${theme === 'light' ? 'dark' : 'light'} mode`}
              aria-label="Toggle theme"
            >
              {theme === 'light' ? <Moon size={16} /> : <Sun size={16} />}
            </button>
          </div>

          <div className="mb-5 grid grid-cols-2 rounded-[9px] border border-[#e5dced] bg-[#f3edf6] p-1 dark:border-[#2e253e] dark:bg-[#211b2d]">
            <button
              type="button"
              className={`h-[34px] cursor-pointer rounded-[7px] border-0 text-[13.5px] font-semibold ${
                portal === 'user'
                  ? 'bg-white text-[#18131d] shadow-xs dark:bg-[#171320] dark:text-[#f5f2f8]'
                  : 'bg-transparent text-[#5d5368] hover:text-[#18131d] dark:text-[#afa4be] dark:hover:text-[#f5f2f8]'
              }`}
              onClick={() => {
                setPortal('user');
                setUserAction('login');
                setError(null);
                setFieldErrors({});
              }}
            >
              User Login
            </button>
            <button
              type="button"
              className={`h-[34px] cursor-pointer rounded-[7px] border-0 text-[13.5px] font-semibold ${
                portal === 'admin'
                  ? 'bg-white text-[#18131d] shadow-xs dark:bg-[#171320] dark:text-[#f5f2f8]'
                  : 'bg-transparent text-[#5d5368] hover:text-[#18131d] dark:text-[#afa4be] dark:hover:text-[#f5f2f8]'
              }`}
              onClick={() => {
                setPortal('admin');
                setUserAction('login');
                setError(null);
                setFieldErrors({});
              }}
            >
              Admin Login
            </button>
          </div>

          {error && (
            <div className={`${ui.alertBase} ${ui.badgeDanger} mb-3.5`}>
              <span>{error}</span>
            </div>
          )}

          <form onSubmit={handleSubmit} className="grid gap-3.5">
            {!isRegister ? (
              <label className="flex flex-col gap-1.5">
                <span className={ui.label}>{portal === 'admin' ? 'Admin Username or Email' : 'Username or Email'}</span>
                <input
                  className={ui.input}
                  value={usernameOrEmail}
                  onChange={(e) => setUsernameOrEmail(e.target.value)}
                  placeholder={portal === 'admin' ? 'admin or admin@quizroyale.com' : 'ranjan or ranjan@example.com'}
                  required
                  autoFocus
                />
              </label>
            ) : (
              <>
                <label className="flex flex-col gap-1.5">
                  <span className={ui.label}>Username</span>
                  <input
                    className={ui.input}
                    value={username}
                    onChange={(e) => setUsername(e.target.value)}
                    placeholder="3-50 characters"
                    minLength={3}
                    maxLength={50}
                    required
                    autoFocus
                  />
                  {fieldErrors.username && (
                    <span className="text-xs text-[#b91c1c] dark:text-red-400">{fieldErrors.username}</span>
                  )}
                </label>

                <label className="flex flex-col gap-1.5">
                  <span className={ui.label}>Email</span>
                  <input
                    type="email"
                    className={ui.input}
                    value={email}
                    onChange={(e) => setEmail(e.target.value)}
                    placeholder="you@example.com"
                    required
                  />
                  {fieldErrors.email && (
                    <span className="text-xs text-[#b91c1c] dark:text-red-400">{fieldErrors.email}</span>
                  )}
                </label>
              </>
            )}

            <label className="flex flex-col gap-1.5">
              <span className={ui.label}>Password</span>
              <div className="relative flex items-center">
                <input
                  type={showPassword ? 'text' : 'password'}
                  className={`${ui.input} w-full pr-10`}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  placeholder={isRegister ? 'Strong password (8+ chars, A-z, 0-9, !@#)' : 'Enter password'}
                  minLength={isRegister ? 8 : 1}
                  maxLength={isRegister ? 128 : undefined}
                  required
                />
                <button
                  type="button"
                  className="absolute right-2.5 cursor-pointer border-0 bg-transparent p-1 text-[#877a94] hover:text-[#18131d] dark:text-[#7c708e] dark:hover:text-[#f5f2f8]"
                  onClick={() => setShowPassword((prev) => !prev)}
                  aria-label={showPassword ? 'Hide password' : 'Show password'}
                  title={showPassword ? 'Hide password' : 'Show password'}
                >
                  {showPassword ? <EyeOff size={15} /> : <Eye size={15} />}
                </button>
              </div>
              {fieldErrors.password && (
                <span className="text-xs text-[#b91c1c] dark:text-red-400">{fieldErrors.password}</span>
              )}
              {isRegister && (
                <ul className="mt-1 mb-0 grid list-none gap-1 rounded-[8px] border border-[#e5dced] bg-[#faf7fb] p-2.5 text-[11.5px] dark:border-[#2e253e] dark:bg-[#0f0c14]">
                  {passwordStatus.checks.map((check) => (
                    <li
                      key={check.label}
                      className={`flex items-center gap-1.5 ${
                        check.passed
                          ? 'text-[#047857] dark:text-emerald-400'
                          : 'text-[#5d5368] dark:text-[#afa4be]'
                      }`}
                    >
                      {check.passed ? <CheckCircle2 size={12} /> : <Circle size={12} />}
                      <span>{check.label}</span>
                    </li>
                  ))}
                  {username.trim().length >= 3 && (
                    <li
                      className={`flex items-center gap-1.5 ${
                        passwordStatus.avoidsUsername
                          ? 'text-[#047857] dark:text-emerald-400'
                          : 'text-[#b91c1c] dark:text-red-400'
                      }`}
                    >
                      {passwordStatus.avoidsUsername ? <CheckCircle2 size={12} /> : <Circle size={12} />}
                      <span>Cannot contain your username</span>
                    </li>
                  )}
                </ul>
              )}
            </label>

            <button type="submit" className={`${ui.btnBase} ${ui.btnPrimary} mt-1`} disabled={submitting}>
              {submitting
                ? 'Authenticating...'
                : portal === 'admin'
                  ? 'Sign In as Admin'
                  : isRegister
                    ? 'Create Account'
                    : 'Sign In to Arena'}
            </button>
          </form>

          {portal === 'user' && (
            <div className="mt-4.5 border-t border-[#e5dced] pt-3.5 text-center text-[13px] text-[#5d5368] dark:border-[#2e253e] dark:text-[#afa4be]">
              {isRegister ? 'Already have a player account?' : "Don't have a player account?"}{' '}
              <button
                type="button"
                className="cursor-pointer border-0 bg-transparent p-0 font-semibold text-[#7c3aed] hover:underline dark:text-[#c084fc]"
                onClick={() => {
                  setUserAction(isRegister ? 'login' : 'register');
                  setError(null);
                  setFieldErrors({});
                }}
              >
                {isRegister ? 'Back to User Login' : 'Register'}
              </button>
            </div>
          )}
        </div>
      </section>
    </div>
  );
}
