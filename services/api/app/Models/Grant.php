<?php

namespace App\Models;

use Carbon\CarbonImmutable;
use Illuminate\Database\Eloquent\Concerns\HasUuids;
use Illuminate\Database\Eloquent\Model;

class Grant extends Model
{
    use HasUuids;

    protected $guarded = [];

    protected $casts = ['starts_at' => 'immutable_datetime', 'ends_at' => 'immutable_datetime', 'revoked_at' => 'immutable_datetime'];

    /** 'full' expands to both benefits. */
    public function scopes(): array
    {
        return $this->scope === 'full' ? ['log', 'download'] : [$this->scope];
    }

    public function validAt(CarbonImmutable $t): bool
    {
        return $this->revoked_at === null && $this->starts_at->lte($t) && ($this->ends_at === null || $t->lt($this->ends_at));
    }
}
