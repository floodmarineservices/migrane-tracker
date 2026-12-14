<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class FreeWindow extends Model
{
    protected $table = 'free_windows';

    protected $guarded = [];

    protected $primaryKey = 'user_id';

    public $incrementing = false;

    protected $keyType = 'string';

    protected $casts = [
        'expires_at' => 'immutable_datetime', 'used_at' => 'immutable_datetime', 'revoked_at' => 'immutable_datetime',
        'first_save_at' => 'immutable_datetime', 'paid_through' => 'immutable_datetime', 'last_sync_at' => 'immutable_datetime',
    ];
}
