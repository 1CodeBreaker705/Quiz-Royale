import { Client, type IMessage } from '@stomp/stompjs';
import { useCallback, useEffect, useRef, useState } from 'react';
import type { BattleRoomEvent, BattleSubmissionAck, OptionChoice } from '../types/api';

export type WsStatus = 'connecting' | 'connected' | 'reconnecting' | 'disconnected';

interface UseBattleSocketOptions {
  roomCode: string | undefined;
  token: string | null;
  enabled: boolean;
  onEvent: (event: BattleRoomEvent) => void;
  onAck?: (ack: BattleSubmissionAck) => void;
  onWsError: (message: string) => void;
}

export function buildWsUrl(): string {
  const explicitWs = import.meta.env.VITE_WS_URL?.trim();
  if (explicitWs) {
    return explicitWs.replace(/\/+$/, '');
  }

  const apiBase = import.meta.env.VITE_API_BASE_URL?.trim();
  if (apiBase) {
    const url = new URL(apiBase);
    const proto = url.protocol === 'https:' ? 'wss:' : 'ws:';
    return `${proto}//${url.host}/ws`;
  }

  const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  return `${proto}//${window.location.host}/ws`;
}

export function useBattleSocket({
  roomCode,
  token,
  enabled,
  onEvent,
  onAck,
  onWsError,
}: UseBattleSocketOptions) {
  const clientRef = useRef<Client | null>(null);
  const [wsStatus, setWsStatus] = useState<WsStatus>('disconnected');

  const onEventRef = useRef(onEvent);
  const onAckRef = useRef(onAck);
  const onWsErrorRef = useRef(onWsError);
  onEventRef.current = onEvent;
  onAckRef.current = onAck;
  onWsErrorRef.current = onWsError;

  useEffect(() => {
    if (!enabled || !roomCode || !token) {
      setWsStatus('disconnected');
      return;
    }

    setWsStatus('connecting');
    let isDisposed = false;
    let hadConnectedOnce = false;
    let reconnectWarnTimer: number | null = null;

    const clearReconnectTimer = () => {
      if (reconnectWarnTimer !== null) {
        window.clearTimeout(reconnectWarnTimer);
        reconnectWarnTimer = null;
      }
    };

    const scheduleReconnectBanner = () => {
      if (isDisposed || !hadConnectedOnce) return;
      if (!navigator.onLine) {
        clearReconnectTimer();
        setWsStatus('reconnecting');
        return;
      }
      if (reconnectWarnTimer === null) {
        reconnectWarnTimer = window.setTimeout(() => {
          reconnectWarnTimer = null;
          if (!isDisposed) {
            setWsStatus('reconnecting');
          }
        }, 1500);
      }
    };

    const onOffline = () => scheduleReconnectBanner();
    window.addEventListener('offline', onOffline);

    const client = new Client({
      brokerURL: buildWsUrl(),
      connectHeaders: {
        Authorization: `Bearer ${token}`,
      },
      reconnectDelay: 2500,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      onConnect: () => {
        if (isDisposed) return;
        clearReconnectTimer();
        hadConnectedOnce = true;
        setWsStatus('connected');

        client.subscribe(`/topic/room/${roomCode}`, (frame: IMessage) => {
          if (isDisposed) return;
          onEventRef.current(JSON.parse(frame.body) as BattleRoomEvent);
        });

        client.subscribe('/user/queue/battle', (frame: IMessage) => {
          if (isDisposed) return;
          onAckRef.current?.(JSON.parse(frame.body) as BattleSubmissionAck);
        });

        client.subscribe('/user/queue/errors', (frame: IMessage) => {
          if (isDisposed) return;
          try {
            const payload = JSON.parse(frame.body) as { message?: string };
            onWsErrorRef.current(payload.message || 'WebSocket request rejected');
          } catch {
            onWsErrorRef.current('WebSocket request rejected');
          }
        });
      },
      onWebSocketClose: () => {
        if (isDisposed) return;
        if (hadConnectedOnce) {
          scheduleReconnectBanner();
        } else {
          setWsStatus('connecting');
        }
      },
      onStompError: (frame) => {
        if (isDisposed) return;
        onWsErrorRef.current(frame.headers['message'] || 'STOMP broker error');
      },
    });

    clientRef.current = client;
    client.activate();

    return () => {
      isDisposed = true;
      clearReconnectTimer();
      window.removeEventListener('offline', onOffline);
      clientRef.current = null;
      client.deactivate();
      setWsStatus('disconnected');
    };
  }, [roomCode, token, enabled]);

  const sendReady = useCallback(
    (ready: boolean) => {
      const client = clientRef.current;
      if (!client?.connected || !roomCode) return false;
      client.publish({
        destination: `/app/room/${roomCode}/ready`,
        body: JSON.stringify({ ready }),
      });
      return true;
    },
    [roomCode]
  );

  const sendStart = useCallback(
    (excludeQuestionIds?: number[]) => {
      const client = clientRef.current;
      if (!client?.connected || !roomCode) return false;
      client.publish({
        destination: `/app/room/${roomCode}/start`,
        body: JSON.stringify(excludeQuestionIds?.length ? { excludeQuestionIds } : {}),
      });
      return true;
    },
    [roomCode]
  );

  const sendAnswer = useCallback(
    (questionNumber: number, selectedOption: OptionChoice) => {
      const client = clientRef.current;
      if (!client?.connected || !roomCode) return false;
      client.publish({
        destination: `/app/room/${roomCode}/answer`,
        body: JSON.stringify({ questionNumber, selectedOption }),
      });
      return true;
    },
    [roomCode]
  );

  return { wsStatus, sendReady, sendStart, sendAnswer };
}
