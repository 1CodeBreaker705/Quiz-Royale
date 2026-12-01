import { Client, type IMessage } from '@stomp/stompjs';
import { Send, Terminal, Wifi } from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { ui } from '../components/ui';
import { useAuth } from '../context/AuthContext';
import { buildWsUrl } from '../services/useBattleSocket';
import type { PingResponse } from '../types/api';

interface LogEntry {
  id: number;
  channel: string;
  payload: PingResponse;
}

export function SocketTestPage() {
  const { token } = useAuth();
  const clientRef = useRef<Client | null>(null);
  const [connected, setConnected] = useState(false);
  const [message, setMessage] = useState('hello socket');
  const [logs, setLogs] = useState<LogEntry[]>([]);
  const [wsError, setWsError] = useState<string | null>(null);

  useEffect(() => {
    if (!token) return;
    const client = new Client({
      brokerURL: buildWsUrl(),
      connectHeaders: { Authorization: `Bearer ${token}` },
      reconnectDelay: 3000,
      onConnect: () => {
        setConnected(true);
        setWsError(null);
        client.subscribe('/topic/pong', (frame: IMessage) => {
          const parsed = JSON.parse(frame.body) as PingResponse;
          setLogs((prev) => [
            { id: Date.now() + Math.random(), channel: '/topic/pong (broadcast)', payload: parsed },
            ...prev,
          ]);
        });
        client.subscribe('/user/queue/reply', (frame: IMessage) => {
          const parsed = JSON.parse(frame.body) as PingResponse;
          setLogs((prev) => [
            { id: Date.now() + Math.random(), channel: '/user/queue/reply (private)', payload: parsed },
            ...prev,
          ]);
        });
      },
      onWebSocketClose: () => setConnected(false),
      onStompError: (frame) => setWsError(frame.headers['message'] || 'STOMP error'),
    });

    clientRef.current = client;
    client.activate();

    return () => {
      clientRef.current = null;
      client.deactivate();
    };
  }, [token]);

  const sendPing = (destination: '/app/ping' | '/app/ping/private') => {
    if (!clientRef.current?.connected) return;
    clientRef.current.publish({
      destination,
      body: JSON.stringify({ message }),
    });
  };

  return (
    <main className={ui.pageNarrow}>
      <div className={ui.pageHeader}>
        <div>
          <h1 className={ui.pageTitle}>WebSocket & STOMP Bench</h1>
          <p className={ui.pageSubtitle}>
            Live diagnostics for <span className="font-mono">/ws</span> handshake, JWT STOMP{' '}
            <span className="font-mono">CONNECT</span>, <span className="font-mono">/topic/pong</span> broadcasts, and{' '}
            <span className="font-mono">/user/queue/reply</span> private messages.
          </p>
        </div>
        <span className={`${ui.badgeBase} ${connected ? ui.badgeSuccess : ui.badgeWarn}`}>
          <Wifi size={12} /> {connected ? 'STOMP Connected' : 'Connecting...'}
        </span>
      </div>

      {wsError && (
        <div className={`${ui.alertBase} ${ui.badgeDanger} mb-4`}>
          <span>{wsError}</span>
        </div>
      )}

      <section className={`${ui.card} mb-5 grid gap-3.5`}>
        <label className="flex flex-col gap-1.5">
          <span className={ui.label}>Test Payload Message</span>
          <input className={ui.input} value={message} onChange={(e) => setMessage(e.target.value)} />
        </label>
        <div className="flex flex-wrap gap-2.5">
          <button
            type="button"
            className={`${ui.btnBase} ${ui.btnPrimary}`}
            disabled={!connected}
            onClick={() => sendPing('/app/ping')}
          >
            <Send size={14} />
            <span>Send Broadcast (/app/ping)</span>
          </button>
          <button
            type="button"
            className={`${ui.btnBase} ${ui.btnSecondary}`}
            disabled={!connected}
            onClick={() => sendPing('/app/ping/private')}
          >
            <Terminal size={14} />
            <span>Send Private (/app/ping/private)</span>
          </button>
        </div>
      </section>

      <section className={ui.card}>
        <div className={ui.cardHeader}>
          <h2 className={ui.cardTitle}>Received STOMP Frames</h2>
          <button type="button" className={`${ui.btnBase} ${ui.btnSm} ${ui.btnGhost}`} onClick={() => setLogs([])}>
            Clear
          </button>
        </div>
        {logs.length === 0 ? (
          <p className="m-0 text-[13.5px] text-[#5d5368] dark:text-[#afa4be]">
            Send a broadcast or private ping above to inspect live broker frames.
          </p>
        ) : (
          <div className="grid gap-2">
            {logs.map((entry) => (
              <div key={entry.id} className={ui.rosterRow}>
                <div>
                  <div className={`font-mono text-xs font-bold ${ui.accentText}`}>{entry.channel}</div>
                  <div className="mt-0.5 text-[13.5px]">{entry.payload.reply}</div>
                </div>
                <span className="font-mono text-[11.5px] text-[#877a94] dark:text-[#7c708e]">
                  {entry.payload.username}
                </span>
              </div>
            ))}
          </div>
        )}
      </section>
    </main>
  );
}
