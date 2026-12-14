<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Concerns\HasUuids;
use Illuminate\Foundation\Auth\User as Authenticatable;
use Illuminate\Support\Str;
use Laravel\Sanctum\HasApiTokens;

class User extends Authenticatable
{
    use HasApiTokens, HasUuids;

    protected $fillable = ['email', 'password', 'email_verified_at'];

    protected $hidden = ['password', 'mfa_secret'];

    protected function casts(): array
    {
        return [
            'email_verified_at' => 'immutable_datetime',
            'password' => 'hashed',
            'mfa_secret' => 'encrypted',
        ];
    }

    protected static function booted(): void
    {
        static::creating(function (User $u) {
            $u->support_id ??= 'MT-'.strtoupper(Str::random(8));
        });
    }

    public function identities()
    {
        return $this->hasMany(Identity::class);
    }

    public function devices()
    {
        return $this->hasMany(Device::class);
    }

    public function grants()
    {
        return $this->hasMany(Grant::class, 'beneficiary_id');
    }

    public function roles()
    {
        return $this->hasMany(RoleAssignment::class)->whereNull('revoked_at');
    }

    public function hasRole(string ...$roles): bool
    {
        return $this->roles()->whereIn('role', $roles)->exists();
    }

    public function maskedEmail(): ?string
    {
        if (! $this->email) {
            return null;
        }
        [$local, $domain] = explode('@', $this->email, 2);

        return substr($local, 0, 1).str_repeat('•', max(1, strlen($local) - 1)).'@'.$domain;
    }
}
