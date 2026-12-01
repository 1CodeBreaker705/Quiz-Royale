import { Activity, BookOpen, LogOut, Moon, Shield, Sun, Swords, Terminal } from 'lucide-react';
import { useEffect, useState } from 'react';
import { NavLink, useNavigate } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { useTheme } from '../context/ThemeContext';
import { authApi } from '../services/api';
import { ui } from './ui';

export function Navbar() {
  const { user, logout } = useAuth();
  const { theme, toggleTheme } = useTheme();
  const navigate = useNavigate();
  const [backendUp, setBackendUp] = useState<boolean | null>(null);

  useEffect(() => {
    let mounted = true;
    const check = () => {
      authApi
        .health()
        .then(() => mounted && setBackendUp(true))
        .catch(() => mounted && setBackendUp(false));
    };
    check();
    const timer = window.setInterval(check, 30000);
    return () => {
      mounted = false;
      window.clearInterval(timer);
    };
  }, []);

  if (!user) return null;

  const navCls = ({ isActive }: { isActive: boolean }) =>
    `inline-flex items-center gap-1.5 whitespace-nowrap rounded-lg px-3 py-1.5 text-[13.5px] font-semibold transition ${
      isActive
        ? 'bg-gradient-to-r from-[#f5f3ff] via-[#fdf2f8] to-[#fff1f2] text-[#9d174d] ring-1 ring-[#f5b8d9] dark:from-purple-500/15 dark:via-pink-500/15 dark:to-rose-500/15 dark:text-pink-300 dark:ring-pink-500/30'
        : 'text-[#5d5368] hover:bg-[#f3edf6] hover:text-[#18131d] dark:text-[#afa4be] dark:hover:bg-[#211b2d] dark:hover:text-[#f5f2f8]'
    }`;

  return (
    <header className="sticky top-0 z-30 border-b border-[#e5dced] bg-white dark:border-[#2e253e] dark:bg-[#171320]">
      <div className="mx-auto flex h-[60px] max-w-[1220px] items-center justify-between gap-3 px-4 sm:px-6">
        <div className="flex items-center gap-4 lg:gap-6">
          <NavLink to="/" className="flex items-center gap-2.5 whitespace-nowrap text-base font-extrabold tracking-tight">
            <span
              className={`grid h-[30px] w-[30px] shrink-0 place-items-center rounded-lg ${ui.accentGradient} text-white`}
              aria-hidden="true"
            >
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4">
                <polygon points="12 2 20 8.5 17 21 7 21 4 8.5 12 2" />
                <path d="M9 12l2 2 4-4" />
              </svg>
            </span>
            <span>Quiz Royale</span>
          </NavLink>

          <nav className="flex items-center gap-1 overflow-x-auto" aria-label="Primary">
            <NavLink to="/" end className={navCls}>
              <Swords size={15} />
              <span>Arena</span>
            </NavLink>
            <NavLink to="/practice" className={navCls}>
              <BookOpen size={15} />
              <span>Practice</span>
            </NavLink>
            <NavLink to="/socket-test" className={navCls}>
              <Terminal size={15} />
              <span>Socket Bench</span>
            </NavLink>
            {user.role === 'ADMIN' && (
              <NavLink to="/admin" className={navCls}>
                <Shield size={15} />
                <span>Admin Bank</span>
              </NavLink>
            )}
          </nav>
        </div>

        <div className="flex shrink-0 items-center gap-2">
          <div
            className="hidden items-center gap-1.5 whitespace-nowrap rounded-full border border-[#e5dced] bg-[#f3edf6] px-2.5 py-1 text-xs font-semibold text-[#5d5368] xl:inline-flex dark:border-[#2e253e] dark:bg-[#211b2d] dark:text-[#afa4be]"
            title="Backend API status"
          >
            <span
              className={`inline-block h-[7px] w-[7px] rounded-full ${
                backendUp === true
                  ? 'bg-[#047857] dark:bg-emerald-400'
                  : backendUp === false
                    ? 'bg-[#b91c1c] dark:bg-red-400'
                    : 'bg-[#b45309] dark:bg-amber-400'
              }`}
            />
            <Activity size={12} />
            <span>{backendUp === true ? 'API Ready' : backendUp === false ? 'Offline' : 'Checking'}</span>
          </div>

          <button
            type="button"
            className={ui.btnIcon}
            onClick={toggleTheme}
            aria-label={`Switch to ${theme === 'light' ? 'dark' : 'light'} mode`}
            title={`Switch to ${theme === 'light' ? 'dark' : 'light'} mode`}
          >
            {theme === 'light' ? <Moon size={16} /> : <Sun size={16} />}
          </button>

          <div className="hidden items-center gap-2 whitespace-nowrap rounded-lg border border-[#e5dced] bg-[#f3edf6] px-2.5 py-1 text-[13px] font-semibold sm:inline-flex dark:border-[#2e253e] dark:bg-[#211b2d]">
            <span>{user.username}</span>
            <span className="rounded bg-gradient-to-r from-[#f5f3ff] via-[#fdf2f8] to-[#fff1f2] px-1.5 py-0.5 font-mono text-[10.5px] font-bold tracking-wider text-[#9d174d] dark:from-purple-500/20 dark:via-pink-500/20 dark:to-rose-500/20 dark:text-pink-300">
              {user.role}
            </span>
          </div>

          <button
            type="button"
            className={`${ui.btnBase} ${ui.btnSm} ${ui.btnGhost}`}
            onClick={() => {
              logout();
              navigate('/auth');
            }}
            title="Sign out"
          >
            <LogOut size={15} />
            <span>Sign out</span>
          </button>
        </div>
      </div>
    </header>
  );
}
