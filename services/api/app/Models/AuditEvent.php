<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Support\Str;
use LogicException;

/** Append-only. Updates and deletes are refused. */
class AuditEvent extends Model
{
    public const UPDATED_AT = null;

    protected $guarded = [];

    protected $casts = ['old_state' => 'array', 'new_state' => 'array', 'created_at' => 'immutable_datetime'];

    protected static function booted(): void
    {
        static::updating(fn () => throw new LogicException('Audit events are append-only'));
        static::deleting(fn () => throw new LogicException('Audit events are append-only'));
    }

    public static function record(string $action, ?string $actor, ?string $target, ?array $old, ?array $new, ?string $reason = null): self
    {
        return self::create([
            'action' => $action, 'actor_id' => $actor, 'target_id' => $target,
            'old_state' => $old, 'new_state' => $new, 'reason' => $reason,
            'request_id' => request()?->header('X-Request-Id') ?? (string) Str::uuid(),
        ]);
    }
}
