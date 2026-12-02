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
    let hadConnectedOnce = false;

    const client = new Client({
      brokerURL: buildWsUrl(),
      connectHeaders: {
        Authorization: `Bearer ${token}`,
      },
      reconnectDelay: 2500,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      onConnect: () => {
        hadConnectedOnce = true;
        setWsStatus('connected');

        client.subscribe(`/topic/room/${roomCode}`, (frame: IMessage) => {
          onEventRef.current(JSON.parse(frame.body) as BattleRoomEvent);
        });

        client.subscribe('/user/queue/battle', (frame: IMessage) => {
          onAckRef.current?.(JSON.parse(frame.body) as BattleSubmissionAck);
        });

        client.subscribe('/user/queue/errors', (frame: IMessage) => {
          try {
            const payload = JSON.parse(frame.body) as { message?: string };
            onWsErrorRef.current(payload.message || 'WebSocket request rejected');
          } catch {
            onWsErrorRef.current('WebSocket request rejected');
          }
        });
      },
      onWebSocketClose: () => {
        setWsStatus(hadConnectedOnce ? 'reconnecting' : 'connecting');
      },
      onStompError: (frame) => {
        onWsErrorRef.current(frame.headers['message'] || 'STOMP broker error');
      },
    });

    clientRef.current = client;
    client.activate();

    return () => {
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

  const sendStart = useCallback(() => {
    const client = clientRef.current;
    if (!client?.connected || !roomCode) return false;
    client.publish({
      destination: `/app/room/${roomCode}/start`,
      body: '{}',
    });
    return true;
  }, [roomCode]);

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

  const simulateDrop = useCallback(() => {
    const client = clientRef.current;
    if (!client) return;
    // Triggers underlying socket drop & automatic reconnect within grace period
    client.forceDisconnect();
  }, []);

  return { wsStatus, sendReady, sendStart, sendAnswer, simulateDrop };
}
