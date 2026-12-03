import { createContext, useCallback, useContext, useEffect, useState, type ReactNode } from 'react';
import { authApi, getStoredToken, onUnauthorized, setStoredToken } from '../services/api';
import { clearSeenQuestionIds } from '../services/seenQuestions';
import type { UserResponse, UserRole } from '../types/api';

interface AuthContextValue {
  user: UserResponse | null;
  token: string | null;
  loading: boolean;
  login: (usernameOrEmail: string, password: string, expectedRole?: UserRole) => Promise<UserResponse>;
  register: (username: string, email: string, password: string) => Promise<UserResponse>;
  logout: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

function isTokenExpired(token: string): boolean {
  try {
    const parts = token.split('.');
    if (parts.length !== 3) return true;
    const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const padded = base64.padEnd(base64.length + ((4 - (base64.length % 4)) % 4), '=');
    const payload = JSON.parse(atob(padded)) as { exp?: number };
    return typeof payload.exp === 'number' && payload.exp * 1000 <= Date.now();
  } catch {
    return true;
  }
}

function readValidStoredToken(): string | null {
  const saved = getStoredToken();
  if (!saved) return null;
  if (isTokenExpired(saved)) {
    setStoredToken(null);
    clearSeenQuestionIds();
    return null;
  }
  return saved;
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [user, setUser] = useState<UserResponse | null>(null);
  const [token, setToken] = useState<string | null>(() => readValidStoredToken());
  const [loading, setLoading] = useState<boolean>(() => Boolean(readValidStoredToken()));

  const logout = useCallback(() => {
    const activeToken = getStoredToken();
    if (activeToken && !isTokenExpired(activeToken)) {
      authApi.logout().catch(() => {});
    }
    clearSeenQuestionIds();
    setStoredToken(null);
    setToken(null);
    setUser(null);
    setLoading(false);
  }, []);

  useEffect(() => {
    onUnauthorized(logout);
  }, [logout]);

  useEffect(() => {
    let active = true;
    const saved = readValidStoredToken();
    if (!saved) {
      setToken(null);
      setLoading(false);
      return;
    }

    authApi
      .me()
      .then((me) => {
        if (active) {
          setUser(me);
          setToken(saved);
        }
      })
      .catch(() => {
        if (active) {
          logout();
        }
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => {
      active = false;
    };
  }, [logout]);

  const login = async (usernameOrEmail: string, password: string, expectedRole?: UserRole) => {
    const res = await authApi.login({ usernameOrEmail, password, expectedRole });
    setStoredToken(res.token);
    setToken(res.token);
    setUser(res.user);
    return res.user;
  };

  const register = async (username: string, email: string, password: string) => {
    const res = await authApi.register({ username, email, password });
    setStoredToken(res.token);
    setToken(res.token);
    setUser(res.user);
    return res.user;
  };

  return (
    <AuthContext.Provider value={{ user, token, loading, login, register, logout }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
