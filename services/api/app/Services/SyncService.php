<?php

namespace App\Services;

use App\Models\FreeWindow;
use App\Models\User;
use Carbon\CarbonImmutable;
use Illuminate\Support\Facades\Crypt;
use Illuminate\Support\Facades\DB;

/**
 * Offline-first sync (brief section 23). Each mutation is applied and receipted atomically.
 * Same mutation ID + same payload = duplicate; same ID + different payload = error.
 * A stale base revision is a conflict, and a stale update never revives a deletion.
 */
class SyncService
{
    public const TYPES = ['episode', 'symptom', 'exposure', 'dose', 'medicine', 'follow_up', 'check_in', 'day_review', 'relief', 'preference'];

    /** Record types that count as a "new diary entry" for the free window and logging access. */
    public const ENTRY_TYPES = ['episode', 'symptom', 'exposure', 'dose', 'check_in', 'relief'];

    public function __construct(private AccessService $access) {}

    public function push(User $user, string $deviceId, array $mutations): array
    {
        return array_map(fn (array $m) => $this->apply($user, $deviceId, $m), $mutations);
    }

    private function apply(User $user, string $deviceId, array $m): array
    {
        $hash = hash('sha256', json_encode([$m['entity_id'], $m['operation'], $m['type'], $m['base_revision'] ?? null, $m['payload'] ?? null, $m['occurred_at'] ?? null, $m['episode_id'] ?? null]));
        $base = ['mutation_id' => $m['mutation_id'], 'entity_id' => $m['entity_id']];

        return DB::transaction(function () use ($user, $deviceId, $m, $hash, $base) {
            $receipt = DB::table('mutation_receipts')->where('user_id', $user->id)->where('mutation_id', $m['mutation_id'])->first();
            if ($receipt) {
                return $receipt->payload_hash === $hash
                    ? $base + ['status' => 'duplicate', 'revision' => $receipt->revision]
                    : $base + ['status' => 'validation', 'error' => 'mutation_id_reused'];
            }

            $existing = DB::table('records')->where('user_id', $user->id)->where('id', $m['entity_id'])->lockForUpdate()->first();
            $baseRev = $m['base_revision'] ?? null;
            if ($existing && (int) $baseRev !== (int) $existing->revision) {
                return $base + ['status' => 'conflict', 'server' => $this->present($existing)];
            }
            if (! $existing && $baseRev !== null) {
                return $base + ['status' => 'conflict', 'server' => null];
            }
            if (! $existing && $m['operation'] === 'delete') {
                return $this->receipt($user, $m, $hash, 'accepted', null, $base);
            }

            $isNewEntry = ! $existing && $m['operation'] === 'upsert' && in_array($m['type'], self::ENTRY_TYPES, true);
            if ($isNewEntry && ! $this->mayCreate($user, $m)) {
                return $base + ['status' => 'access_denied', 'error' => 'logging_requires_subscription'];
            }

            $rev = $this->nextRevision($user);
            $row = [
                'type' => $m['type'],
                'episode_id' => $m['episode_id'] ?? null,
                'occurred_at' => isset($m['occurred_at']) ? CarbonImmutable::parse($m['occurred_at'])->utc() : null,
                'revision' => $rev,
                'payload' => $m['operation'] === 'delete' ? null : Crypt::encryptString(json_encode($m['payload'] ?? new \stdClass)),
                'deleted' => $m['operation'] === 'delete',
                'updated_by_device' => $deviceId,
                'updated_at' => now(),
            ];
            if ($existing) {
                DB::table('records')->where('user_id', $user->id)->where('id', $m['entity_id'])->update($row);
            } else {
                DB::table('records')->insert($row + ['id' => $m['entity_id'], 'user_id' => $user->id, 'created_at' => now()]);
            }
            if ($isNewEntry) {
                $this->startFreeWindow($user, $m);
            }

            return $this->receipt($user, $m, $hash, 'accepted', $rev, $base);
        });
    }

    /** Logging allowed now, or a pre-expiry offline save that is being delivered late. */
    private function mayCreate(User $user, array $m): bool
    {
        $decision = $this->access->decide($user);
        if ($decision['benefits']['new_log']) {
            return true;
        }
        $savedAt = isset($m['saved_at']) ? CarbonImmutable::parse($m['saved_at']) : null;
        $freeUntil = $decision['free_until'] ? CarbonImmutable::parse($decision['free_until']) : null;

        return $savedAt && $freeUntil && $savedAt->lt($freeUntil) && $savedAt->lte(now())
            && $savedAt->gte(CarbonImmutable::parse($user->created_at));
    }

    /** Earliest valid save starts the window. Server time, or a provisional client time that is plausible. */
    private function startFreeWindow(User $user, array $m): void
    {
        $now = CarbonImmutable::now();
        $claimed = isset($m['saved_at']) ? CarbonImmutable::parse($m['saved_at']) : null;
        $start = ($claimed && $claimed->lte($now) && $claimed->gte(CarbonImmutable::parse($user->created_at))) ? $claimed : $now;
        $fw = FreeWindow::find($user->id);
        if (! $fw) {
            FreeWindow::create(['user_id' => $user->id, 'first_save_at' => $start, 'source' => $start->eq($now) ? 'server' : 'provisional']);
        } elseif ($start->lt($fw->first_save_at)) {
            $fw->update(['first_save_at' => $start]);
        }
    }

    private function receipt(User $user, array $m, string $hash, string $status, ?int $rev, array $base): array
    {
        DB::table('mutation_receipts')->insert([
            'mutation_id' => $m['mutation_id'], 'user_id' => $user->id, 'payload_hash' => $hash,
            'status' => $status, 'revision' => $rev, 'created_at' => now(), 'updated_at' => now(),
        ]);

        return $base + ['status' => $status, 'revision' => $rev];
    }

    private function nextRevision(User $user): int
    {
        $row = DB::table('users')->where('id', $user->id)->lockForUpdate()->first();
        $next = $row->revision + 1;
        DB::table('users')->where('id', $user->id)->update(['revision' => $next]);

        return $next;
    }

    public function pull(User $user, ?string $cursor, int $limit = 200): ?array
    {
        $after = 0;
        if ($cursor !== null) {
            try {
                $c = json_decode(Crypt::decryptString($cursor), true);
            } catch (\Throwable) {
                return null;
            }
            if (($c['u'] ?? null) !== $user->id) {
                return null;
            }
            $after = (int) $c['r'];
        }
        $rows = DB::table('records')->where('user_id', $user->id)->where('revision', '>', $after)
            ->orderBy('revision')->limit($limit + 1)->get();
        $hasMore = $rows->count() > $limit;
        $rows = $rows->take($limit);
        $last = $rows->last()?->revision ?? $after;

        return [
            'changes' => $rows->map(fn ($r) => $this->present($r))->values()->all(),
            'next_cursor' => Crypt::encryptString(json_encode(['u' => $user->id, 'r' => $last])),
            'has_more' => $hasMore,
        ];
    }

    private function present(object $r): array
    {
        return [
            'entity_id' => $r->id,
            'type' => $r->type,
            'episode_id' => $r->episode_id,
            'occurred_at' => $r->occurred_at ? CarbonImmutable::parse($r->occurred_at)->toIso8601ZuluString() : null,
            'revision' => (int) $r->revision,
            'deleted' => (bool) $r->deleted,
            'payload' => $r->payload ? json_decode(Crypt::decryptString($r->payload), true) : null,
        ];
    }
}
