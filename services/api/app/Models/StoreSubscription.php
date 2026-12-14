<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;

class StoreSubscription extends Model
{
    protected $table = 'store_subscriptions';

    protected $guarded = [];

    protected $casts = [
        'expires_at' => 'immutable_datetime', 'used_at' => 'immutable_datetime', 'revoked_at' => 'immutable_datetime',
        'first_save_at' => 'immutable_datetime', 'paid_through' => 'immutable_datetime', 'last_sync_at' => 'immutable_datetime',
    ];
}
