<?php

use Illuminate\Foundation\Inspiring;
use Illuminate\Support\Facades\Artisan;

Artisan::command('inspire', function () {
    $this->comment(Inspiring::quote());
})->purpose('Display an inspiring quote');

use App\Models\AuditEvent;
use App\Models\RoleAssignment;
use App\Models\User;

/*
 * One-time owner bootstrap against a verified account UUID (never an email string).
 * Refuses if an owner already exists. Run on the server; the owner then enrols MFA from the phone.
 */
Artisan::command('migrane:bootstrap-owner {account_id}', function (string $account_id) {
    if (RoleAssignment::whereNull('revoked_at')->where('role', 'owner')->exists()) {
        $this->error('An owner already exists.');

        return 1;
    }
    $user = User::find($account_id);
    if (! $user) {
        $this->error('No such account.');

        return 1;
    }
    RoleAssignment::create(['user_id' => $user->id, 'role' => 'owner']);
    AuditEvent::record('role.owner_bootstrapped', null, $user->id, null, ['role' => 'owner'], 'bootstrap');
    $this->info('Owner set for support ID '.$user->support_id);
})->purpose('Appoint the first owner');
