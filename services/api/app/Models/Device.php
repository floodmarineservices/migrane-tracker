<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Concerns\HasUuids;
use Illuminate\Database\Eloquent\Model;

class Device extends Model
{
    use HasUuids;

    protected $table = 'devices';

    protected $guarded = [];

    protected $casts = [
        'expires_at' => 'immutable_datetime', 'used_at' => 'immutable_datetime', 'revoked_at' => 'immutable_datetime',
        'first_save_at' => 'immutable_datetime', 'paid_through' => 'immutable_datetime', 'last_sync_at' => 'immutable_datetime',
    ];
}
