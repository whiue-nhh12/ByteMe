package org.example.service;

import org.example.dto.*;
import org.example.entity.AccountStatus;
import org.example.repository.AccountRepository;
import org.example.common.ApiError;
import org.example.shared.api.Role;
import org.springframework.stereotype.Service;

@Service
public class RegisterService {
    private final AccountRepository repository;
    private final PasswordHasher passwords;

    public RegisterService(AccountRepository repository, PasswordHasher passwords) {
        this.repository = repository;
        this.passwords = passwords;
    }

    public AccountRecord register(RegisterCommand command) {
        RegisterCommand validated = AuthValidation.registration(command);
        if (repository.existsByEmailOrPhone(validated.email(), validated.phone())) throw new DuplicateAccountException();
        AccountRecord result = repository.createCustomer(new NewCustomer(validated.fullName(), validated.email(), validated.phone(), passwords.hash(validated.password())));
        if (result.role() != Role.CUSTOMER || result.status() != AccountStatus.ACTIVE)
            throw new AccountPersistenceException(new IllegalStateException("Repository vi phạm createCustomer"));
        return result;
    }
}
