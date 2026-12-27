package com.nhom9.quanlychitieu

import com.nhom9.quanlychitieu.model.AuthValidation
import org.junit.Assert.*
import org.junit.Test

class AuthValidationTest {
    @Test fun emailMustBePresentAndHaveAValidShape() {
        for (email in listOf("", "   ", "anh", "anh@", "a b@example.com", "a@@example.com")) {
            assertNotNull("Email invalid: $email", AuthValidation.emailError(email))
        }
        assertNull(AuthValidation.emailError(" minhanh@example.test "))
    }

    @Test fun loginRequiresPasswordWithoutChangingItsCharacters() {
        assertNotNull(AuthValidation.loginError("minhanh@example.test", ""))
        assertNull(AuthValidation.loginError("minhanh@example.test", "  secret  "))
    }

    @Test fun registrationChecksNameLengthAndPasswordConfirmation() {
        assertNotNull(AuthValidation.registerError(" ", "anh@example.test", "123456", "123456"))
        assertNotNull(AuthValidation.registerError("a".repeat(61), "anh@example.test", "123456", "123456"))
        assertNotNull(AuthValidation.registerError("Minh Anh", "bad", "123456", "123456"))
        assertNotNull(AuthValidation.registerError("Minh Anh", "anh@example.test", "12345", "12345"))
        assertNotNull(AuthValidation.registerError("Minh Anh", "anh@example.test", "123456", "654321"))
        assertNull(AuthValidation.registerError(" Nguyễn Minh Anh ", " anh@example.test ", "123456", "123456"))
    }
}
